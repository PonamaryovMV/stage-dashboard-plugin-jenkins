package io.jenkins.plugins.fleetstages.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

/**
 * Deterministic unit tests for {@link GraphCache} using a fake {@link java.util.function.LongSupplier} clock.
 */
public class GraphCacheTest {

    private static final long SIX_HOURS_MS = TimeUnit.HOURS.toMillis(6);
    private static final long THREE_SECONDS_MS = TimeUnit.SECONDS.toMillis(3);

    private static RunGraphDto dto(String uid, boolean building) {
        return new RunGraphDto(
                uid, "FP-1", "app", "AC/FP-1/app", "/job/AC/job/FP-1/job/app/",
                1, "/job/AC/job/FP-1/job/app/1/", building ? "RUNNING" : "SUCCESS",
                building, 1000L, 500L, null, 0, Collections.emptyList());
    }

    @Test
    public void defaultSingletonAndConstructorValidation() {
        assertNotNull(GraphCache.get());
        assertEquals(3000, GraphCache.DEFAULT_MAX_COMPLETED_ENTRIES);
        assertEquals(SIX_HOURS_MS, GraphCache.DEFAULT_COMPLETED_TTL_MILLIS);
        assertEquals(THREE_SECONDS_MS, GraphCache.DEFAULT_ACTIVE_TTL_MILLIS);

        assertThrows(IllegalArgumentException.class,
                () -> new GraphCache(0, SIX_HOURS_MS, THREE_SECONDS_MS, () -> 1000L));
        assertThrows(IllegalArgumentException.class,
                () -> new GraphCache(10, -1L, THREE_SECONDS_MS, () -> 1000L));
        assertThrows(IllegalArgumentException.class,
                () -> new GraphCache(10, SIX_HOURS_MS, -1L, () -> 1000L));
    }

    @Test
    public void completedCachingAndSixHourSlidingTtlEviction() {
        AtomicLong clock = new AtomicLong(1_000_000L);
        GraphCache cache = new GraphCache(10, SIX_HOURS_MS, THREE_SECONDS_MS, clock::get);
        AtomicInteger loads = new AtomicInteger();

        RunGraphDto first = cache.getOrCompute("AC/FP-1/app#1", false, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#1", false);
        });
        assertEquals(1, loads.get());
        assertEquals(1, cache.completedSize());
        assertEquals(0, cache.activeSize());

        // Access after 5 hours refreshes access timestamp
        clock.addAndGet(TimeUnit.HOURS.toMillis(5));
        RunGraphDto hit = cache.getOrCompute("AC/FP-1/app#1", false, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#1", false);
        });
        assertSame(first, hit);
        assertEquals(1, loads.get());

        // 2 hours later (7h total, 2h since last access) -> still cached
        clock.addAndGet(TimeUnit.HOURS.toMillis(2));
        cache.getOrCompute("AC/FP-1/app#1", false, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#1", false);
        });
        assertEquals(1, loads.get());

        // Advance full 6h without access -> evicted
        clock.addAndGet(SIX_HOURS_MS);
        assertEquals(0, cache.completedSize());

        cache.getOrCompute("AC/FP-1/app#1", false, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#1", false);
        });
        assertEquals(2, loads.get());
    }

    @Test
    public void maxCapacityLruEvictionEvictsLeastRecentlyAccessed() {
        AtomicLong clock = new AtomicLong(10_000L);
        GraphCache cache = new GraphCache(2, SIX_HOURS_MS, THREE_SECONDS_MS, clock::get);
        AtomicInteger loadsA = new AtomicInteger();
        AtomicInteger loadsB = new AtomicInteger();
        AtomicInteger loadsC = new AtomicInteger();

        cache.getOrCompute("run-a", false, () -> {
            loadsA.incrementAndGet();
            return dto("a", false);
        });
        cache.getOrCompute("run-b", false, () -> {
            loadsB.incrementAndGet();
            return dto("b", false);
        });

        // Access run-a so run-b becomes the eldest (least recently used) entry
        clock.addAndGet(1000L);
        cache.getOrCompute("run-a", false, () -> {
            loadsA.incrementAndGet();
            return dto("a", false);
        });
        assertEquals(1, loadsA.get());

        // Inserting run-c should evict run-b, keeping run-a and run-c
        cache.getOrCompute("run-c", false, () -> {
            loadsC.incrementAndGet();
            return dto("c", false);
        });
        assertEquals(2, cache.completedSize());

        cache.getOrCompute("run-a", false, () -> {
            loadsA.incrementAndGet();
            return dto("a", false);
        });
        assertEquals(1, loadsA.get());

        cache.getOrCompute("run-b", false, () -> {
            loadsB.incrementAndGet();
            return dto("b", false);
        });
        assertEquals(2, loadsB.get());
    }

    @Test
    public void activeMicroCacheThreeSecondTtl() {
        AtomicLong clock = new AtomicLong(50_000L);
        GraphCache cache = new GraphCache(10, SIX_HOURS_MS, THREE_SECONDS_MS, clock::get);
        AtomicInteger loads = new AtomicInteger();

        RunGraphDto first = cache.getOrCompute("AC/FP-1/app#7", true, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#7", true);
        });
        assertEquals(1, loads.get());
        assertEquals(1, cache.activeSize());
        assertEquals(0, cache.completedSize());

        // Within 3s window -> micro-cache hit
        clock.addAndGet(2_999L);
        RunGraphDto hit = cache.getOrCompute("AC/FP-1/app#7", true, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#7", true);
        });
        assertSame(first, hit);
        assertEquals(1, loads.get());

        // At exact 3000ms boundary -> expired
        clock.addAndGet(1L);
        assertEquals(0, cache.activeSize());
        cache.getOrCompute("AC/FP-1/app#7", true, () -> {
            loads.incrementAndGet();
            return dto("FP-1/app#7", true);
        });
        assertEquals(2, loads.get());
        assertEquals(1, cache.activeSize());
    }

    @Test
    public void transitionsFromBuildingToCompletedAndSupportsInvalidateAndClear() {
        AtomicLong clock = new AtomicLong(100_000L);
        GraphCache cache = new GraphCache(10, SIX_HOURS_MS, THREE_SECONDS_MS, clock::get);
        AtomicInteger loads = new AtomicInteger();

        cache.getOrCompute("run-1", true, () -> {
            loads.incrementAndGet();
            return dto("run-1", true);
        });
        assertEquals(1, cache.activeSize());
        assertEquals(0, cache.completedSize());

        // Transition to building=false immediately evicts active entry and populates completed LRU
        clock.addAndGet(500L);
        RunGraphDto completed = cache.getOrCompute("run-1", false, () -> {
            loads.incrementAndGet();
            return dto("run-1", false);
        });
        assertEquals(2, loads.get());
        assertEquals(0, cache.activeSize());
        assertEquals(1, cache.completedSize());

        // Subsequent call past 3s still hits completed LRU cache
        clock.addAndGet(5_000L);
        RunGraphDto cachedCompleted = cache.getOrCompute("run-1", false, () -> {
            loads.incrementAndGet();
            return dto("run-1", false);
        });
        assertSame(completed, cachedCompleted);
        assertEquals(2, loads.get());

        // Even if caller passes building=true but loader returns completed DTO, it moves to completed cache
        cache.getOrCompute("run-2", true, () -> dto("run-2", false));
        assertEquals(0, cache.activeSize());
        assertEquals(2, cache.completedSize());

        // invalidate() removes single entry
        cache.invalidate("run-1");
        cache.invalidate(null);
        assertEquals(1, cache.completedSize());

        // clear() removes both active and completed entries
        cache.getOrCompute("run-active", true, () -> dto("run-active", true));
        assertEquals(1, cache.activeSize());
        cache.clear();
        assertEquals(0, cache.activeSize());
        assertEquals(0, cache.completedSize());
    }

    @Test
    public void singleFlightDeduplicatesConcurrentMissesAndFreezesCachedDto() throws Exception {
        AtomicLong clock = new AtomicLong(10_000L);
        GraphCache cache = new GraphCache(10, SIX_HOURS_MS, THREE_SECONDS_MS, clock::get);
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<RunGraphDto>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> cache.getOrCompute("sf-run#1", false, () -> {
                    loads.incrementAndGet();
                    entered.countDown();
                    try {
                        release.await(2, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return dto("sf-run#1", false);
                })));
            }
            entered.await(2, TimeUnit.SECONDS);
            release.countDown();

            RunGraphDto first = futures.get(0).get(3, TimeUnit.SECONDS);
            for (Future<RunGraphDto> f : futures) {
                assertSame(first, f.get(3, TimeUnit.SECONDS));
            }
            assertEquals(1, loads.get());
            assertThrows(UnsupportedOperationException.class, () -> first.getStages().clear());
            assertThrows(UnsupportedOperationException.class, () -> first.getTags().put("k", "v"));

            cache.putCompleted("sf-run#1|asm|d=2|u=2|usr=alice", dto("sf-run#1", false));
            assertNotNull(cache.getCompletedIfPresent("sf-run#1|asm|d=2|u=2|usr=alice"));
            cache.invalidate("sf-run#1");
            assertEquals(0, cache.completedSize());
        } finally {
            pool.shutdownNow();
        }
    }
}

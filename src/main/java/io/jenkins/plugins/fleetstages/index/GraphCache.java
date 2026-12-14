package io.jenkins.plugins.fleetstages.index;

import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Two-level thread-safe cache for {@link RunGraphDto}:
 * <ul>
 *   <li>Completed builds ({@code !building}): bounded LRU cache with 6-hour access TTL.</li>
 *   <li>Active builds ({@code building}): {@link ConcurrentHashMap} micro-cache with 3-second TTL.</li>
 * </ul>
 */
public class GraphCache {

    public static final int DEFAULT_MAX_COMPLETED_ENTRIES = 3000;
    public static final long DEFAULT_COMPLETED_TTL_MILLIS = TimeUnit.HOURS.toMillis(6);
    public static final long DEFAULT_ACTIVE_TTL_MILLIS = TimeUnit.SECONDS.toMillis(3);

    private static final GraphCache INSTANCE = new GraphCache();

    private final int maxCompletedEntries;
    private final long completedTtlMillis;
    private final long activeTtlMillis;
    private final LongSupplier clock;

    private final Object completedLock = new Object();
    private final LinkedHashMap<String, CacheEntry> completedCache;
    private final ConcurrentHashMap<String, CacheEntry> activeCache = new ConcurrentHashMap<>();

    public GraphCache() {
        this(
                DEFAULT_MAX_COMPLETED_ENTRIES,
                DEFAULT_COMPLETED_TTL_MILLIS,
                DEFAULT_ACTIVE_TTL_MILLIS,
                System::currentTimeMillis);
    }

    public GraphCache(
            int maxCompletedEntries,
            long completedTtlMillis,
            long activeTtlMillis,
            LongSupplier clock) {
        if (maxCompletedEntries < 1) {
            throw new IllegalArgumentException("maxCompletedEntries must be >= 1");
        }
        if (completedTtlMillis < 0 || activeTtlMillis < 0) {
            throw new IllegalArgumentException("TTL values must be >= 0");
        }
        this.maxCompletedEntries = maxCompletedEntries;
        this.completedTtlMillis = completedTtlMillis;
        this.activeTtlMillis = activeTtlMillis;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.completedCache = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                return size() > GraphCache.this.maxCompletedEntries;
            }
        };
    }

    public static GraphCache get() {
        return INSTANCE;
    }

    /**
     * Returns a cached graph for {@code runKey} or computes and caches it via {@code loader}.
     */
    public RunGraphDto getOrCompute(String runKey, boolean building, Supplier<RunGraphDto> loader) {
        Objects.requireNonNull(runKey, "runKey must not be null");
        Objects.requireNonNull(loader, "loader must not be null");
        long now = clock.getAsLong();

        if (building) {
            CacheEntry activeEntry = activeCache.get(runKey);
            if (activeEntry != null && !isExpired(now, activeEntry.timestampMillis, activeTtlMillis)) {
                return activeEntry.value;
            }
            RunGraphDto computed = loader.get();
            if (computed != null) {
                long writeTime = clock.getAsLong();
                if (computed.isBuilding()) {
                    if (activeTtlMillis > 0) {
                        activeCache.put(runKey, new CacheEntry(computed, writeTime));
                    } else {
                        activeCache.remove(runKey);
                    }
                } else {
                    storeCompleted(runKey, computed, writeTime);
                }
            }
            return computed;
        }

        // Transitioning to completed: always evict any stale active micro-cache entry.
        activeCache.remove(runKey);

        synchronized (completedLock) {
            CacheEntry entry = completedCache.get(runKey);
            if (entry != null) {
                if (!isExpired(now, entry.timestampMillis, completedTtlMillis)) {
                    entry.timestampMillis = now;
                    return entry.value;
                }
                completedCache.remove(runKey);
            }
        }

        RunGraphDto computed = loader.get();
        if (computed != null) {
            long writeTime = clock.getAsLong();
            if (computed.isBuilding()) {
                if (activeTtlMillis > 0) {
                    activeCache.put(runKey, new CacheEntry(computed, writeTime));
                }
            } else {
                storeCompleted(runKey, computed, writeTime);
            }
        }
        return computed;
    }

    public void invalidate(String runKey) {
        if (runKey == null) {
            return;
        }
        activeCache.remove(runKey);
        synchronized (completedLock) {
            completedCache.remove(runKey);
        }
    }

    public void clear() {
        activeCache.clear();
        synchronized (completedLock) {
            completedCache.clear();
        }
    }

    public int completedSize() {
        long now = clock.getAsLong();
        synchronized (completedLock) {
            if (completedTtlMillis == 0) {
                completedCache.clear();
                return 0;
            }
            Iterator<Map.Entry<String, CacheEntry>> it = completedCache.entrySet().iterator();
            while (it.hasNext()) {
                if (isExpired(now, it.next().getValue().timestampMillis, completedTtlMillis)) {
                    it.remove();
                }
            }
            return completedCache.size();
        }
    }

    public int activeSize() {
        long now = clock.getAsLong();
        if (activeTtlMillis == 0) {
            activeCache.clear();
            return 0;
        }
        activeCache.entrySet().removeIf(e -> isExpired(now, e.getValue().timestampMillis, activeTtlMillis));
        return activeCache.size();
    }

    private void storeCompleted(String runKey, RunGraphDto value, long timestampMillis) {
        activeCache.remove(runKey);
        if (completedTtlMillis == 0) {
            return;
        }
        synchronized (completedLock) {
            completedCache.put(runKey, new CacheEntry(value, timestampMillis));
        }
    }

    private static boolean isExpired(long now, long timestampMillis, long ttlMillis) {
        return ttlMillis == 0 || (now - timestampMillis) >= ttlMillis;
    }

    private static final class CacheEntry {
        private final RunGraphDto value;
        private long timestampMillis;

        private CacheEntry(RunGraphDto value, long timestampMillis) {
            this.value = value;
            this.timestampMillis = timestampMillis;
        }
    }
}

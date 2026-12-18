package io.jenkins.plugins.fleetstages.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/**
 * Fast unit tests for {@link FolderRingBuffer} (#A3, #A8) and {@link QueueRunCollector} {@code apps:} (#A4).
 */
public class FolderRingBufferAndSearchTest {

    @Test
    public void protectsBuildingRunsFromEvictionAndTrimsOnCapacityDrop() {
        AtomicInteger cap = new AtomicInteger(3);
        FolderRingBuffer buffer = new FolderRingBuffer(cap::get);

        RunRef activeLong = new RunRef("app/long#1", "app/long", "long", 1, 100L, true, "RUNNING");
        buffer.upsert(activeLong);
        buffer.upsert(new RunRef("app/fast#1", "app/fast", "fast", 1, 200L, false, "SUCCESS"));
        buffer.upsert(new RunRef("app/fast#2", "app/fast", "fast", 2, 300L, false, "SUCCESS"));
        buffer.upsert(new RunRef("app/fast#3", "app/fast", "fast", 3, 400L, false, "SUCCESS"));

        List<RunRef> snap = buffer.snapshot();
        assertEquals(3, snap.size());
        assertTrue("Active RUNNING build must not be evicted (#A3)",
                snap.stream().anyMatch(r -> "app/long#1".equals(r.getKey())));
        assertFalse("Oldest completed build should be evicted first",
                snap.stream().anyMatch(r -> "app/fast#1".equals(r.getKey())));

        // #A8: Shrinking capacity immediately trims completed entries while keeping active build
        cap.set(2);
        buffer.trimToCapacity();
        List<RunRef> trimmed = buffer.snapshot();
        assertEquals(2, trimmed.size());
        assertTrue(trimmed.stream().anyMatch(r -> "app/long#1".equals(r.getKey())));
        assertTrue(trimmed.stream().anyMatch(r -> "app/fast#3".equals(r.getKey())));
    }

    @Test
    public void appsSearchMatcherMatchesExactAppsBeyondRegexLimit() {
        QueueRunCollector.SearchMatcher matcher = QueueRunCollector.compileSearch(
                "apps:service-01,service-26,folder/service-30");
        assertNotNull(matcher);
        assertTrue(matcher.matches("service-01", "FP", "AC/FP/service-01", 1, null));
        assertTrue(matcher.matches("service-26", "FP", "AC/FP/service-26", 2, null));
        assertTrue(matcher.matches("service-30", "FP", "folder/service-30", 3, null));
        assertFalse(matcher.matches("service-02", "FP", "AC/FP/service-02", 4, null));
    }
}

package io.jenkins.plugins.fleetstages.index;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Thread-safe bounded ring buffer of {@link RunRef} keyed by run key for O(1) upsert and deletion.
 */
final class FolderRingBuffer {

    private final IntSupplier capacitySupplier;
    private final Map<String, RunRef> entries;

    FolderRingBuffer(int capacity) {
        this(() -> capacity);
    }

    FolderRingBuffer(IntSupplier capacitySupplier) {
        this.capacitySupplier = capacitySupplier;
        this.entries = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, RunRef> eldest) {
                return size() > Math.max(1, FolderRingBuffer.this.capacitySupplier.getAsInt());
            }
        };
    }

    synchronized void upsert(RunRef ref) {
        entries.put(ref.getKey(), ref);
    }

    synchronized void remove(String key) {
        entries.remove(key);
    }

    synchronized List<RunRef> snapshot() {
        return new ArrayList<>(entries.values());
    }
}

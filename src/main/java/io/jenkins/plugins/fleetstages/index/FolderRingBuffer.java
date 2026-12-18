package io.jenkins.plugins.fleetstages.index;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Thread-safe bounded ring buffer of {@link RunRef} keyed by run key for O(1) upsert and deletion.
 * Active ({@code building}) runs are protected from capacity eviction (#A3).
 */
final class FolderRingBuffer {

    private final IntSupplier capacitySupplier;
    private final Map<String, RunRef> entries;

    FolderRingBuffer(int capacity) {
        this(() -> capacity);
    }

    FolderRingBuffer(IntSupplier capacitySupplier) {
        this.capacitySupplier = capacitySupplier;
        this.entries = new LinkedHashMap<>(16, 0.75f, false);
    }

    synchronized void upsert(RunRef ref) {
        entries.put(ref.getKey(), ref);
        trimToCapacity();
    }

    synchronized void trimToCapacity() {
        int cap = Math.max(1, capacitySupplier.getAsInt());
        if (entries.size() <= cap) {
            return;
        }
        Iterator<Map.Entry<String, RunRef>> it = entries.entrySet().iterator();
        while (entries.size() > cap && it.hasNext()) {
            Map.Entry<String, RunRef> entry = it.next();
            if (!entry.getValue().isBuilding()) {
                it.remove();
            }
        }
    }

    synchronized void remove(String key) {
        entries.remove(key);
    }

    synchronized void removeByPrefix(String keyPrefix) {
        if (keyPrefix == null || keyPrefix.isEmpty()) {
            return;
        }
        entries.keySet().removeIf(k -> k.startsWith(keyPrefix));
    }

    synchronized List<RunRef> snapshot() {
        return new ArrayList<>(entries.values());
    }

    synchronized int size() {
        return entries.size();
    }
}

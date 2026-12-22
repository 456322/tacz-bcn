package dev.taczbcn;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Render-thread accounting for texture uploads and bounded least-recently-used eviction. */
final class TextureBudget<K> {
    private static final long RECENT_FRAMES = 2;

    private static final class Entry {
        long bytes;
        long lastUseFrame;

        Entry(long bytes, long frame) {
            this.bytes = bytes;
            this.lastUseFrame = frame;
        }
    }

    private final LinkedHashMap<K, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long bytes;

    void record(K key, long sizeBytes, long frame) {
        Objects.requireNonNull(key, "key");
        if (sizeBytes < 0) throw new IllegalArgumentException("Texture size cannot be negative");

        Entry entry = entries.get(key);
        long previous = entry == null ? 0 : entry.bytes;
        long updated = Math.addExact(bytes - previous, sizeBytes);
        if (entry == null) {
            entries.put(key, new Entry(sizeBytes, frame));
        } else {
            entry.bytes = sizeBytes;
            entry.lastUseFrame = frame;
        }
        bytes = updated;
    }

    void touch(K key, long frame) {
        Entry entry = entries.get(key);
        if (entry != null && entry.lastUseFrame != frame) entry.lastUseFrame = frame;
    }

    void remove(K key) {
        Entry entry = entries.remove(key);
        if (entry != null) bytes -= entry.bytes;
    }

    void clear() {
        entries.clear();
        bytes = 0;
    }

    long bytes() {
        return bytes;
    }

    int size() {
        return entries.size();
    }

    /**
     * Removes up to {@code maxEvictions} cold entries, oldest first, until the byte limit is met.
     * A zero limit disables trimming while keeping the budget accounting active.
     */
    List<K> trim(long limitBytes, long frame, int maxEvictions) {
        if (limitBytes < 0) throw new IllegalArgumentException("Texture budget cannot be negative");
        if (limitBytes == 0 || bytes <= limitBytes || maxEvictions <= 0 || entries.isEmpty()) return List.of();

        List<K> evicted = new ArrayList<>(Math.min(maxEvictions, entries.size()));
        Iterator<Map.Entry<K, Entry>> iterator = entries.entrySet().iterator();
        while (bytes > limitBytes && evicted.size() < maxEvictions && iterator.hasNext()) {
            Map.Entry<K, Entry> candidate = iterator.next();
            if (isRecent(candidate.getValue().lastUseFrame, frame)) continue;
            bytes -= candidate.getValue().bytes;
            evicted.add(candidate.getKey());
            iterator.remove();
        }
        return List.copyOf(evicted);
    }

    private static boolean isRecent(long usedFrame, long frame) {
        if (usedFrame >= frame) return true;
        long elapsed = frame - usedFrame;
        return elapsed >= 0 && elapsed <= RECENT_FRAMES;
    }
}

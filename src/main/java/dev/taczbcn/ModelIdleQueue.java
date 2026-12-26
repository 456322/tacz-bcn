package dev.taczbcn;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Render-thread only. Queue IDs, never the expensive displays or a live iterator across frames. */
final class ModelIdleQueue<K> {
    interface Access<K> {
        long lastUsed(Object display);
        boolean ready(Object display) throws ReflectiveOperationException;
        Object cold(K id, Object display) throws ReflectiveOperationException;
        default void afterReplacementBatch() throws ReflectiveOperationException {}
    }

    private final ArrayDeque<K> candidates = new ArrayDeque<>();
    private long lastScan;

    boolean due(long now) {
        return !candidates.isEmpty() || lastScan == 0 || now - lastScan >= TimeUnit.SECONDS.toNanos(1);
    }

    void clear() {
        candidates.clear();
        lastScan = 0;
    }

    int sweep(Map<K, Object> displays, Access<K> access, long now, long timeout, int limit)
            throws ReflectiveOperationException {
        if (timeout <= 0) {
            clear();
            return 0;
        }
        if (!due(now)) return 0;
        if (candidates.isEmpty()) {
            lastScan = now;
            displays.forEach((id, display) -> {
                long used = access.lastUsed(display);
                if (used != 0 && now - used >= timeout) candidates.addLast(id);
            });
        }
        int released = 0;
        try {
            while (limit-- > 0 && !candidates.isEmpty()) {
                K id = candidates.removeFirst();
                Object current = displays.get(id);
                if (current == null) continue;
                long used = access.lastUsed(current);
                if (used == 0 || now - used < timeout || !access.ready(current)) continue;
                Object cold = access.cold(id, current);
                // A warmup, reload or another mod can supersede the candidate. Do not mutate an
                // instance that a background job or a display-stand snapshot might still hold.
                if (cold != null && access.lastUsed(current) == used && displays.get(id) == current
                        && displays.replace(id, current, cold)) released++;
            }
        } finally {
            // Refresh relationships once, even if a later candidate failed after a successful swap.
            if (released != 0) access.afterReplacementBatch();
        }
        return released;
    }
}

package dev.taczbcn;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

/** Render-thread metadata only. The real texture objects belong to Oculus. */
final class MaterialCache {
    record Maps(Object holder, int normal, int specular) {}
    record InUse(int base, int normal, int specular) {
        boolean protects(int id, Maps maps) {
            return base == id || (normal > 0 && normal == maps.normal())
                    || (specular > 0 && specular == maps.specular());
        }
    }
    interface Backend {
        Maps identify(int base, Object holder) throws ReflectiveOperationException;
        Object lookup(int base) throws ReflectiveOperationException;
        void release(int base) throws ReflectiveOperationException;
    }

    private static final class Entry {
        final Maps maps;
        long lastUse;

        Entry(Maps maps, long now) {
            this.maps = maps;
            this.lastUse = now;
        }
    }

    private final Int2ObjectOpenHashMap<Entry> entries = new Int2ObjectOpenHashMap<>();
    private final IntOpenHashSet excluded = new IntOpenHashSet();

    void used(Backend backend, int id, Object holder, long now) throws ReflectiveOperationException {
        if (excluded.contains(id)) return;
        Entry current = entries.get(id);
        if (current != null && current.maps.holder() == holder) {
            current.lastUse = now;
            return;
        }
        Maps maps = backend.identify(id, holder);
        if (maps == null) {
            entries.remove(id);
            excluded.add(id);
        } else {
            entries.put(id, new Entry(maps, now));
        }
    }

    int expire(Backend backend, long now, long timeout, InUse active, int limit) throws ReflectiveOperationException {
        if (timeout <= 0 || entries.isEmpty()) return 0;
        int released = 0;
        // Releasing a pair can re-enter forget() for both auxiliary texture IDs.
        for (int id : entries.keySet().toIntArray()) {
            Entry entry = entries.get(id);
            if (entry == null || now - entry.lastUse < timeout || active.protects(id, entry.maps)) continue;
            entries.remove(id);
            // GL can reuse an ID immediately. Never evict a replacement holder.
            if (backend.lookup(id) != entry.maps.holder()) continue;
            backend.release(id);
            if (++released >= limit) break;
        }
        return released;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    boolean releaseForBase(Backend backend, int id, InUse active) throws ReflectiveOperationException {
        Entry entry = entries.get(id);
        if (entry == null) return true;
        if (active.protects(id, entry.maps) || backend.lookup(id) != entry.maps.holder()) return false;
        backend.release(id);
        entries.remove(id, entry);
        return true;
    }

    void forget(int id) {
        entries.remove(id);
        excluded.remove(id);
    }

    void clear() {
        entries.clear();
        excluded.clear();
    }
}

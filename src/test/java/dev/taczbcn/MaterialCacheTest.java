package dev.taczbcn;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class MaterialCacheTest {
    private static final MaterialCache.InUse FREE = new MaterialCache.InUse(0, 0, 0);
    private final MaterialCache cache = new MaterialCache();
    private final Map<Integer, Object> holders = new HashMap<>();
    private int classifications;
    private final MaterialCache.Backend backend = new MaterialCache.Backend() {
        @Override
        public MaterialCache.Maps identify(int base, Object holder) {
            classifications++;
            if (base == 99) return null;
            return new MaterialCache.Maps(holder, base + 100, base + 200);
        }

        @Override
        public Object lookup(int base) {
            return holders.get(base);
        }

        @Override
        public void release(int base) {
            assertNotNull(holders.remove(base));
            cache.forget(base);
            cache.forget(base + 100);
            cache.forget(base + 200);
        }
    };

    private void use(int base, long now) throws ReflectiveOperationException {
        cache.used(backend, base, holders.computeIfAbsent(base, key -> new Object()), now);
    }

    @Test
    public void budgetReleaseProtectsCurrentlyBoundMapsAndReusedHandles() throws Exception {
        use(5, 0);
        assertFalse(cache.releaseForBase(backend, 5, new MaterialCache.InUse(0, 105, 0)));
        assertFalse(cache.releaseForBase(backend, 5, new MaterialCache.InUse(0, 0, 205)));
        assertTrue(cache.releaseForBase(backend, 5, FREE));
        assertFalse(holders.containsKey(5));
        assertTrue(cache.isEmpty());
        use(5, 1);
        Object replacement = new Object();
        holders.put(5, replacement);
        assertFalse(cache.releaseForBase(backend, 5, FREE));
        assertSame(replacement, holders.get(5));
    }

    @Test
    public void repeatedUseDefersEvictionAndNextRequestRecreatesThePair() throws Exception {
        use(1, 0);
        Object first = holders.get(1);
        use(1, 9);
        assertEquals(1, classifications);
        assertEquals(0, cache.expire(backend, 10, 10, FREE, 16));
        assertEquals(1, cache.expire(backend, 19, 10, FREE, 16));
        use(1, 21);
        assertNotSame(first, holders.get(1));
        assertEquals(2, classifications);
    }

    @Test
    public void pinsTheBaseAndBothLiveShaderInputs() throws Exception {
        for (int i = 1; i <= 4; i++) use(i, 0);
        assertEquals(1, cache.expire(backend, 20, 10, new MaterialCache.InUse(1, 102, 203), 16));
        assertFalse(holders.containsKey(4));
        assertEquals(3, cache.expire(backend, 30, 10, FREE, 16));
    }

    @Test
    public void skipsReusedIdsAndExcludedTexturesAndForgetsThemOnReload() throws Exception {
        use(1, 0);
        use(99, 0);
        use(99, 3);
        assertEquals(2, classifications);
        Object replacement = new Object();
        holders.put(1, replacement);
        assertEquals(0, cache.expire(backend, 20, 10, FREE, 16));
        assertSame(replacement, holders.get(1));
        assertTrue(holders.containsKey(99));
        cache.clear();
        use(99, 25);
        assertEquals(3, classifications);
        assertTrue(cache.isEmpty());
    }

    @Test
    public void respectsOptOutAndPerSweepBudgetAndHandlesReentrantDeletion() throws Exception {
        for (int i = 1; i <= 20; i++) use(i, 0);
        assertEquals(0, cache.expire(backend, 20, 0, FREE, 16));
        assertEquals(16, cache.expire(backend, 20, 10, FREE, 16));
        assertEquals(4, cache.expire(backend, 21, 10, FREE, 16));
        assertTrue(cache.isEmpty());
    }
}

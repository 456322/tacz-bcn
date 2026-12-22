package dev.taczbcn;

import org.junit.Test;

import static org.junit.Assert.*;

public class TextureCopiesTest {
    private static TextureCopies.Blocks blocks(int bytes) {
        return new TextureCopies.Blocks(4, 4, 0x8e8c, false, false, new byte[bytes]);
    }

    @Test
    public void replacementAndTrimmingKeepAccountingExact() {
        var cache = new TextureCopies<String>();
        cache.put("a", blocks(32), 0, 64);
        cache.put("b", blocks(32), 0, 64);
        cache.put("a", blocks(48), 0, 64);
        assertNull(cache.take("b"));
        assertEquals(48, cache.bytes());
        cache.put("c", blocks(128), 0, 64);
        assertEquals(48, cache.bytes());
        cache.trim(0, 0, 0);
        assertEquals(0, cache.bytes());
        cache.put("d", blocks(16), 0, 0);
        assertNull(cache.take("d"));
    }

    @Test
    public void onlyEvictedCopiesExpireAndTakingTransfersOwnershipOnce() {
        var cache = new TextureCopies<String>();
        var active = blocks(16);
        cache.put("live", active, 0, 128);
        cache.put("cold", blocks(16), 25, 128);
        cache.trim(128, 74, 50);
        assertEquals(32, cache.bytes());
        cache.trim(128, 75, 50);
        assertNull(cache.take("cold"));
        assertSame(active, cache.take("live"));
        assertNull(cache.take("live"));
        assertEquals(0, cache.bytes());
    }
}

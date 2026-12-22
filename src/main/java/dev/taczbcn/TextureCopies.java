package dev.taczbcn;

import java.util.LinkedHashMap;

/** Compressed data produced by the worker. Never download a live GL texture to populate this cache. */
final class TextureCopies<K> {
    record Blocks(int width, int height, int format, boolean blur, boolean clamp, byte[] data) {}
    private record Item(Blocks blocks, long idleSince) {}
    private final LinkedHashMap<K, Item> copies = new LinkedHashMap<>();
    private long bytes;

    long bytes() { return bytes; }

    void put(K key, Blocks blocks, long idleSince, long limit) {
        take(key);
        if (blocks.format == 0 || blocks.data.length > limit) return;
        trim(limit - blocks.data.length, 0, 0);
        copies.put(key, new Item(blocks, idleSince));
        bytes += blocks.data.length;
    }

    Blocks take(K key) {
        Item old = copies.remove(key);
        if (old == null) return null;
        bytes -= old.blocks.data.length;
        return old.blocks;
    }

    void trim(long limit, long now, long timeout) {
        var iter = copies.values().iterator();
        while (iter.hasNext()) {
            if (bytes <= limit && timeout == 0) return;
            Item entry = iter.next();
            if (bytes > limit || (timeout > 0 && entry.idleSince != 0 && now - entry.idleSince >= timeout)) {
                bytes -= entry.blocks.data.length;
                iter.remove();
            }
        }
    }
}

package dev.taczbcn;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;

/** Cache successful TaCZ ZIP descriptors only. Resource packs and open ZIP handles are never reused. */
public final class ZipPackCache {
    private static final int LIMIT = 256;
    private static final LinkedHashMap<Path, Entry> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static final ThreadLocal<Stamp> READING = new ThreadLocal<>();

    private record Entry(Stamp stamp, Object descriptor) {}
    private record Stamp(Path path, long size, FileTime modified, FileTime created, Object key) {
        static Stamp read(Path path) {
            try {
                var a = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!a.isRegularFile()) return null;
                return new Stamp(path, a.size(), a.lastModifiedTime(), a.creationTime(), a.fileKey());
            } catch (IOException | SecurityException | UnsupportedOperationException e) {
                return null;
            }
        }
    }

    private ZipPackCache() {}

    public static boolean enabled() {
        return TaczBcn.CONFIG.isLoaded() && TaczBcn.ENABLED.get() && TaczBcn.ZIP_METADATA.get();
    }

    public static Object lookup(Path path) {
        READING.remove();
        Stamp now = Stamp.read(path);
        synchronized (CACHE) {
            Entry old = CACHE.get(path);
            if (old != null && old.stamp.equals(now)) return old.descriptor;
            CACHE.remove(path);
        }
        if (now != null) READING.set(now);
        return null;
    }

    public static void remember(Path path, Object descriptor) {
        Stamp before = READING.get();
        READING.remove();
        if (before == null || descriptor == null || !before.path.equals(path)
                || !before.equals(Stamp.read(path))) return;
        synchronized (CACHE) {
            CACHE.put(path, new Entry(before, descriptor));
            if (CACHE.size() > LIMIT) CACHE.remove(CACHE.keySet().iterator().next());
        }
    }
}

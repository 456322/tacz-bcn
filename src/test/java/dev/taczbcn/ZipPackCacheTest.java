package dev.taczbcn;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.attribute.FileTime;

import static org.junit.Assert.*;

public class ZipPackCacheTest {
    @Rule public TemporaryFolder root = new TemporaryFolder();

    @Test
    public void checksForChangeBeforeAndAfterParsing() throws Exception {
        var path = root.newFile("example.zip").toPath();
        var descriptor = new Object();
        assertNull(ZipPackCache.lookup(path));
        ZipPackCache.remember(path, descriptor);
        assertSame(descriptor, ZipPackCache.lookup(path));
        Files.setLastModifiedTime(path, FileTime.fromMillis(1000000));
        assertNull(ZipPackCache.lookup(path));
        Files.writeString(path, "new content");
        ZipPackCache.remember(path, descriptor);
        assertNull(ZipPackCache.lookup(path));
        ZipPackCache.remember(path, descriptor);
        assertSame(descriptor, ZipPackCache.lookup(path));
        Files.delete(path);
        assertNull(ZipPackCache.lookup(path));
    }

    @Test
    public void doesNotCacheDirectoriesFailuresOrUnpairedReturns() throws Exception {
        var folder = root.newFolder().toPath();
        var path = root.newFile("bad.zip").toPath();
        assertNull(ZipPackCache.lookup(folder));
        ZipPackCache.remember(folder, new Object());
        assertNull(ZipPackCache.lookup(folder));
        assertNull(ZipPackCache.lookup(path));
        ZipPackCache.remember(path, null);
        ZipPackCache.remember(path, new Object());
        assertNull(ZipPackCache.lookup(path));
        ZipPackCache.remember(path, null);
    }
}

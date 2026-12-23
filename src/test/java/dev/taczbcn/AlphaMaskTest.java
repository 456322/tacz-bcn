package dev.taczbcn;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.Test;

import static org.junit.Assert.*;

public class AlphaMaskTest {
    @Test
    public void handlesOffsetsPartialBytesAndEveryAlphaValue() {
        var rgba = java.nio.ByteBuffer.allocateDirect(7 + 257 * 4);
        rgba.position(7);
        for (int i = 0; i < 257; i++) rgba.put(7 + i * 4 + 3, (byte) i);
        var mask = AlphaMask.fromRgba(rgba, 257, 1);
        assertEquals(7, rgba.position());
        assertEquals(33, mask.storedBytes());
        for (int i = 0; i < 257; i++) assertEquals(i > 0 && i < 256, mask.opaqueAt(i, 0));
        assertThrows(IllegalArgumentException.class, () -> AlphaMask.fromRgba(rgba, 258, 1));
        assertEquals(0, AlphaMask.fromRgba(java.nio.ByteBuffer.allocate(32), 2, 4).storedBytes());
    }

    @Test
    public void storesOneBitForEachNonZeroAlphaPixel() {
        try (NativeImage image = new NativeImage(5, 2, false)) {
            int[] alpha = {0, 1, 0, 255, 0, 0, 0, 3, 0, 0};
            for (int i = 0; i < alpha.length; i++) {
                image.setPixelRGBA(i % 5, i / 5, alpha[i] << 24);
            }
            AlphaMask mask = AlphaMask.fromImage(image);
            assertEquals(2, mask.storedBytes());
            for (int i = 0; i < alpha.length; i++) {
                assertEquals(alpha[i] != 0, mask.opaqueAt(i % 5, i / 5));
            }
        }
    }

    @Test
    public void emptyAndFullMasksUseNoBitStorage() {
        try (NativeImage clear = new NativeImage(3, 2, true);
             NativeImage solid = new NativeImage(3, 2, true)) {
            for (int y = 0; y < 2; y++) {
                for (int x = 0; x < 3; x++) solid.setPixelRGBA(x, y, 0xff000000);
            }
            for (int y = 0; y < 2; y++) {
                for (int x = 0; x < 3; x++) clear.setPixelRGBA(x, y, 0);
            }
            AlphaMask empty = AlphaMask.fromImage(clear);
            AlphaMask full = AlphaMask.fromImage(solid);
            assertEquals(0, empty.storedBytes());
            assertEquals(0, full.storedBytes());
            assertTrue(empty.shouldCull(-1, -1, 4, 3));
            assertFalse(full.shouldCull(-1, -1, 4, 3));
        }
    }

    @Test
    public void wrapsUvSampleCoordinatesLikeAcceleratedRendering() {
        try (NativeImage image = new NativeImage(3, 2, true)) {
            image.setPixelRGBA(2, 1, 0xff000000);
            AlphaMask mask = AlphaMask.fromImage(image);
            assertFalse(mask.shouldCull(2, 1, 2, 1));
            assertTrue(mask.shouldCull(0, 0, 1, 0));
            assertFalse(mask.shouldCull(-1, -1, -1, -1));
        }
    }
}

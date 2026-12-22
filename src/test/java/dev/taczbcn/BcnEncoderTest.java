package dev.taczbcn;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.lwjgl.stb.STBDXT.STB_DXT_HIGHQUAL;
import static org.lwjgl.stb.STBDXT.stb_compress_dxt_block;

public class BcnEncoderTest {
    @Test
    public void encodesOpaquePixelsAsBc1InRowMajorBlockOrder() {
        int[] colors = {0xff0000ff, 0x00ff00ff, 0x0000ffff, 0xffffffff};
        int black = 0x000000ff;
        ByteBuffer rgba = rgba(8, 8, (x, y) -> x < 2 && y < 4 ? black : colors[(y / 4) * 2 + x / 4]);

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 8, 8)) {
            ByteBuffer data = assertOutput(encoded, false, 32);
            for (int block = 0; block < colors.length; block++) {
                for (int pixel = 0; pixel < 16; pixel++) {
                    int expected = block == 0 && pixel % 4 < 2 ? black : colors[block];
                    assertColor(data, block * 8, pixel, false, expected);
                }
            }
        }
    }

    @Test
    public void encodesRgbAndAlphaInBc3Blocks() {
        int[] alphas = {255, 0, 96, 192};
        ByteBuffer rgba = rgba(8, 4, (x, y) -> x < 4 ? 0x00ff00ff : 0x0000ff00 | alphas[(x + 2 * y) % 4]);

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 8, 4)) {
            ByteBuffer data = assertOutput(encoded, true, 32);
            for (int pixel = 0; pixel < 16; pixel++) {
                assertColor(data, 8, pixel, true, 0x00ff00ff);
                assertColor(data, 24, pixel, true, 0x0000ff00);
                assertEquals(255, decodeAlpha(data, 0, pixel));

                int expected = alphas[(pixel % 4 + 2 * (pixel / 4)) % 4];
                int actual = decodeAlpha(data, 16, pixel);
                if (expected == 0 || expected == 255) {
                    assertEquals(expected, actual);
                } else {
                    assertNear("alpha at pixel " + pixel, expected, actual, 18);
                }
            }
        }
    }

    @Test
    public void selectsBc3EvenWhenTheOnlyNonOpaquePixelHasAlpha254() {
        ByteBuffer rgba = rgba(4, 4, (x, y) -> x == 3 && y == 3 ? 0xfffffffe : 0xffffffff);

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 4, 4)) {
            ByteBuffer data = assertOutput(encoded, true, 16);
            assertEquals(255, decodeAlpha(data, 0, 14));
            assertEquals(254, decodeAlpha(data, 0, 15));
        }
    }

    @Test
    public void forcesBc3ForOpaquePixelsAndReplicatesNonAlignedEdges() {
        int width = 5, height = 7;
        ByteBuffer rgba = rgba(width, height, (x, y) -> (40 * x << 24) | (30 * y << 16) | (0x80 << 8) | 255);

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, width, height, true)) {
            ByteBuffer data = assertOutput(encoded, true, 64);
            for (int block = 0; block < 4; block++) {
                for (int pixel = 0; pixel < 16; pixel++) {
                    assertEquals(255, decodeAlpha(data, block * 16, pixel));
                }
            }
        }
    }

    @Test
    public void keepsHudTransparencyMaskWhenForcingBc3ForNonAlignedImages() {
        int width = 5, height = 7;
        IntBinaryOperator alpha = (x, y) -> switch ((x + y) % 5) {
            case 0 -> 0;
            case 1 -> 1;
            case 2 -> 255;
            case 3 -> 32;
            default -> 127;
        };
        ByteBuffer rgba = rgba(width, height, (x, y) -> 0x79432100 | alpha.applyAsInt(x, y));

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, width, height, true)) {
            ByteBuffer data = assertOutput(encoded, true, 64);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int block = ((y / 4) * 2 + x / 4) * 16;
                    int pixel = (y % 4) * 4 + x % 4;
                    assertMaskedAlpha(alpha.applyAsInt(Math.min(x, width - 1), Math.min(y, height - 1)),
                            decodeAlpha(data, block, pixel));
                }
            }
        }
    }

    @Test
    public void preservesAlphaZeroOneAnd255InTheSameBlockWithoutChangingColor() {
        int[] alphas = {0, 1, 255, 1};
        ByteBuffer rgba = rgba(4, 4, (x, y) -> (55 * x << 24) | (71 * y << 16) | (144 << 8) | alphas[(x + y) % 4]);
        ByteBuffer stb = stbBc3(rgba);

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 4, 4)) {
            ByteBuffer data = assertOutput(encoded, true, 16);
            for (int pixel = 0; pixel < 16; pixel++) {
                assertEquals(alphas[(pixel % 4 + pixel / 4) % 4], decodeAlpha(data, 0, pixel));
            }
            for (int i = 8; i < 16; i++) {
                assertEquals("BC3 color byte " + i, stb.get(i), data.get(i));
            }
        }
    }

    @Test
    public void preservesAlphaMaskAcrossAllAlphaValuesInMixedBlocks() {
        int blocks = (256 + 12) / 13;
        IntBinaryOperator alpha = (x, y) -> {
            int block = x / 4;
            int pixel = (y * 4 + x % 4 + block) % 16;
            return switch (pixel) {
                case 0 -> 0;
                case 1 -> 1;
                case 2 -> 255;
                default -> Math.min(255, block * 13 + pixel - 3);
            };
        };
        ByteBuffer rgba = rgba(blocks * 4, 4, (x, y) -> 0x5c3f1d00 | alpha.applyAsInt(x, y));

        try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, blocks * 4, 4)) {
            ByteBuffer data = assertOutput(encoded, true, blocks * 16);
            for (int block = 0; block < blocks; block++) {
                for (int pixel = 0; pixel < 16; pixel++) {
                    assertMaskedAlpha(alpha.applyAsInt(4 * block + pixel % 4, pixel / 4), decodeAlpha(data, 16 * block, pixel));
                }
            }
        }
    }

    @Test
    public void preservesAlphaMaskForNarrowAndWideRangesOfPartialAlpha() {
        int[][] fixtures = {
                {0, 1, 2, 3, 4, 5, 6},
                {0, 2, 23, 216, 242, 255},
                {0, 1, 2, 114, 137, 190, 254},
                {0, 1, 26, 76, 127, 178, 229, 254, 255},
                {0, 0, 0, 0, 1, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, 0}
        };
        for (int[] alphas : fixtures) {
            ByteBuffer rgba = rgba(4, 4, (x, y) -> 0x66473300 | alphas[(y * 4 + x) % alphas.length]);
            try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 4, 4)) {
                ByteBuffer data = assertOutput(encoded, true, 16);
                for (int pixel = 0; pixel < 16; pixel++) {
                    assertMaskedAlpha(alphas[pixel % alphas.length], decodeAlpha(data, 0, pixel));
                }
            }
        }
    }

    @Test
    public void keepsStbBytesWhenTheAlphaMaskAlreadyMatches() {
        int[][] fixtures = {{0}, {1}, {0, 255}, {0, 36, 73, 109, 146, 182, 219, 255}, {1, 2, 128, 255}};
        for (int[] alphas : fixtures) {
            ByteBuffer rgba = rgba(4, 4, (x, y) -> 0xc31f3700 | alphas[(y * 4 + x) % alphas.length]);
            try (BcnEncoder.Encoded encoded = BcnEncoder.encode(rgba, 4, 4)) {
                assertArrayEquals(bytes(stbBc3(rgba)), bytes(assertOutput(encoded, true, 16)));
            }
        }
    }

    @Test
    public void replicatesTheLastColumnAndRowInPartialBlocks() {
        int width = 5;
        int height = 7;
        for (boolean hasAlpha : new boolean[]{false, true}) {
            IntBinaryOperator pixels = (x, y) -> {
                int alpha = hasAlpha && (x + y) % 3 == 0 ? 70 : 255;
                return ((40 * x + 15 * y) << 24) | ((7 * x + 30 * y) << 16) | ((200 - 16 * x - 8 * y) << 8) | alpha;
            };
            ByteBuffer odd = rgba(width, height, pixels);
            ByteBuffer padded = rgba(8, 8, (x, y) -> pixels.applyAsInt(Math.min(x, width - 1), Math.min(y, height - 1)));

            try (BcnEncoder.Encoded expected = BcnEncoder.encode(padded, 8, 8);
                 BcnEncoder.Encoded actual = BcnEncoder.encode(odd, width, height)) {
                assertArrayEquals(bytes(expected.data()), bytes(assertOutput(actual, hasAlpha, hasAlpha ? 64 : 32)));
            }
        }
    }

    @Test
    public void readsFromThePositionOfDirectSlicesWithoutMutatingThem() {
        ByteBuffer backing = ByteBuffer.allocateDirect(48);
        for (int i = 0; i < backing.capacity(); i++) {
            backing.put(i, (byte) 0x79);
        }
        for (int i = 11; i < 27; i += 4) {
            backing.putInt(i, 0x00ffffff);
        }
        byte[] before = bytes(backing.duplicate());
        backing.position(5).limit(41);
        ByteBuffer slice = backing.slice();
        for (ByteBuffer input : new ByteBuffer[]{slice, slice.asReadOnlyBuffer()}) {
            input.order(ByteOrder.LITTLE_ENDIAN).position(4).mark().position(6).limit(27);

            try (BcnEncoder.Encoded encoded = BcnEncoder.encode(input, 2, 2)) {
                ByteBuffer data = assertOutput(encoded, false, 8);
                assertColor(data, 0, 0, false, 0x00ffffff);
            }

            assertEquals(6, input.position());
            assertEquals(27, input.limit());
            assertEquals(ByteOrder.LITTLE_ENDIAN, input.order());
            assertEquals(4, input.reset().position());
            assertArrayEquals(before, bytes(backing.duplicate().clear()));
        }
    }

    @Test
    public void rejectsInvalidDimensionsAndBuffers() {
        ByteBuffer rgba = ByteBuffer.allocateDirect(64);
        assertThrows(NullPointerException.class, () -> BcnEncoder.encode(null, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(ByteBuffer.allocate(4), 1, 1));
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(rgba, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(rgba, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(rgba, 1 << 30, 4));
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(rgba, Integer.MAX_VALUE, Integer.MAX_VALUE));

        rgba.position(8).limit(11);
        assertThrows(IllegalArgumentException.class, () -> BcnEncoder.encode(rgba, 1, 1));
    }

    private static ByteBuffer rgba(int width, int height, IntBinaryOperator pixels) {
        ByteBuffer rgba = ByteBuffer.allocateDirect(width * height * 4);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                rgba.putInt(pixels.applyAsInt(x, y));
            }
        }
        return rgba.flip();
    }

    private static ByteBuffer stbBc3(ByteBuffer rgba) {
        ByteBuffer data = ByteBuffer.allocateDirect(16);
        stb_compress_dxt_block(data, rgba, true, STB_DXT_HIGHQUAL);
        return data;
    }

    private static ByteBuffer assertOutput(BcnEncoder.Encoded encoded, boolean hasAlpha, int size) {
        assertEquals(hasAlpha, encoded.hasAlpha());
        ByteBuffer data = encoded.data();
        assertTrue(data.isDirect());
        assertEquals(0, data.position());
        assertEquals(size, data.capacity());
        assertEquals(size, data.remaining());
        return data;
    }

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    private static void assertColor(ByteBuffer data, int offset, int pixel, boolean bc3, int expectedRgba) {
        int first = (int) readLittleEndian(data, offset, 2);
        int second = (int) readLittleEndian(data, offset + 2, 2);
        int code = (int) (readLittleEndian(data, offset + 4, 4) >>> (pixel * 2)) & 3;
        boolean fourColors = bc3 || first > second;
        assertTrue("opaque BC1 pixel uses the transparent selector", fourColors || code != 3);

        int[] a = unpackRgb565(first);
        int[] b = unpackRgb565(second);
        for (int channel = 0; channel < 3; channel++) {
            int decoded = switch (code) {
                case 0 -> a[channel];
                case 1 -> b[channel];
                case 2 -> fourColors ? (2 * a[channel] + b[channel]) / 3 : (a[channel] + b[channel]) / 2;
                default -> (a[channel] + 2 * b[channel]) / 3;
            };
            int expected = (expectedRgba >>> (24 - 8 * channel)) & 0xff;
            assertNear("channel " + channel + " at block offset " + offset + ", pixel " + pixel, expected, decoded, 8);
        }
    }

    private static int[] unpackRgb565(int packed) {
        int r = (packed >>> 11) & 31;
        int g = (packed >>> 5) & 63;
        int b = packed & 31;
        return new int[]{(r << 3) | (r >>> 2), (g << 2) | (g >>> 4), (b << 3) | (b >>> 2)};
    }

    private static int decodeAlpha(ByteBuffer data, int offset, int pixel) {
        int a = Byte.toUnsignedInt(data.get(offset));
        int b = Byte.toUnsignedInt(data.get(offset + 1));
        int code = (int) (readLittleEndian(data, offset + 2, 6) >>> (pixel * 3)) & 7;
        if (code == 0) return a;
        if (code == 1) return b;
        if (a > b) return ((8 - code) * a + (code - 1) * b) / 7;
        if (code == 6) return 0;
        if (code == 7) return 255;
        return ((6 - code) * a + (code - 1) * b) / 5;
    }

    private static long readLittleEndian(ByteBuffer data, int offset, int length) {
        long result = 0;
        for (int i = 0; i < length; i++) {
            result |= (long) Byte.toUnsignedInt(data.get(offset + i)) << (8 * i);
        }
        return result;
    }

    private static void assertNear(String label, int expected, int actual, int tolerance) {
        assertTrue(label + ": expected " + expected + " within " + tolerance + ", got " + actual,
                Math.abs(expected - actual) <= tolerance);
    }

    private static void assertMaskedAlpha(int expected, int actual) {
        assertEquals("zero mask for alpha " + expected, expected == 0, actual == 0);
        if (expected == 255) assertEquals(expected, actual);
        assertNear("alpha", expected, actual, 20);
    }
}

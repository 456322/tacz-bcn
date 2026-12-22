package dev.taczbcn;

import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Objects;

import static org.lwjgl.stb.STBDXT.STB_DXT_HIGHQUAL;
import static org.lwjgl.stb.STBDXT.stb_compress_dxt_block;
import static org.lwjgl.system.MemoryUtil.memAlloc;
import static org.lwjgl.system.MemoryUtil.memFree;

/** Compresses RGBA8 pixels to BC1 or BC3 with STB. */
public final class BcnEncoder {
    private static final int PIXEL_BYTES = 4;
    private static final int BLOCK_EDGE = 4;
    private static final int BLOCK_ROW_BYTES = BLOCK_EDGE * PIXEL_BYTES;
    private static final int BLOCK_PIXELS = BLOCK_EDGE * BLOCK_EDGE;
    private static final int ALPHA_SELECTOR_BITS = BLOCK_PIXELS * 3;

    private BcnEncoder() {
    }

    /** Reads tightly packed rows starting at {@code rgba.position()} without modifying the input. */
    public static Encoded encode(ByteBuffer rgba, int width, int height) {
        return encode(rgba, width, height, false);
    }

    /** Forces the BC3 layout, including for opaque images such as TaCZ HUD textures. */
    static Encoded encode(ByteBuffer rgba, int width, int height, boolean forceBc3) {
        Objects.requireNonNull(rgba, "rgba");
        if (width <= 0 || height <= 0 || !rgba.isDirect()) {
            throw new IllegalArgumentException("Expected positive dimensions and a direct RGBA buffer");
        }
        long pixels = (long) width * height;
        if (pixels > rgba.remaining() / PIXEL_BYTES) {
            throw new IllegalArgumentException("RGBA buffer is too small for the image dimensions");
        }

        int start = rgba.position();
        int end = start + (int) pixels * PIXEL_BYTES;
        boolean hasAlpha = forceBc3;
        for (int offset = start; !hasAlpha && offset < end; offset += PIXEL_BYTES) {
            if (rgba.get(offset + 3) != (byte) 0xFF) {
                hasAlpha = true;
                break;
            }
        }

        int blocksWide = (width - 1) / BLOCK_EDGE + 1;
        int blocksHigh = (height - 1) / BLOCK_EDGE + 1;
        int blockBytes = hasAlpha ? 16 : 8;
        long outputSize = (long) blocksWide * blocksHigh * blockBytes;
        if (outputSize > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Compressed image does not fit in a ByteBuffer");
        }

        ByteBuffer output = memAlloc((int) outputSize);
        try {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer block = stack.malloc(PIXEL_BYTES, BLOCK_EDGE * BLOCK_ROW_BYTES);
                for (int y = 0; y < height; y += BLOCK_EDGE) {
                    for (int x = 0; x < width; x += BLOCK_EDGE) {
                        copyBlock(rgba, start, width, height, x, y, block);
                        stb_compress_dxt_block(output, block, hasAlpha, STB_DXT_HIGHQUAL);
                        if (hasAlpha) preserveAlphaMask(block, output);
                        output.position(output.position() + blockBytes);
                    }
                }
            }
            output.flip();
            return new Encoded(hasAlpha, output);
        } catch (RuntimeException | Error failure) {
            memFree(output);
            throw failure;
        }
    }

    private static void copyBlock(ByteBuffer rgba, int start, int width, int height, int x, int y, ByteBuffer block) {
        int rowBytes = Math.min(BLOCK_EDGE, width - x) * PIXEL_BYTES;
        for (int row = 0; row < BLOCK_EDGE; row++) {
            int src = start + (Math.min(y + row, height - 1) * width + x) * PIXEL_BYTES;
            int dst = row * BLOCK_ROW_BYTES;
            block.put(dst, rgba, src, rowBytes);
            for (int pad = rowBytes; pad < BLOCK_ROW_BYTES; pad += PIXEL_BYTES) {
                block.put(dst + pad, rgba, src + rowBytes - PIXEL_BYTES, PIXEL_BYTES);
            }
        }
    }

    private static void preserveAlphaMask(ByteBuffer block, ByteBuffer output) {
        int offset = output.position();
        // STB writes the maximum and minimum alpha. Only mixed blocks with minimum zero are at risk.
        int max = Byte.toUnsignedInt(output.get(offset));
        if (max == 0 || output.get(offset + 1) != 0) return;

        int zeroSelectors = 1 << 1;
        for (int code = 7; code >= 2 && (8 - code) * max < 7; code--) {
            zeroSelectors |= 1 << code; // A fractional alpha below 1 can read back as zero on the GPU.
        }
        long selectors = 0;
        for (int i = 0; i < ALPHA_SELECTOR_BITS / 8; i++) {
            selectors |= (long) Byte.toUnsignedInt(output.get(offset + 2 + i)) << (8 * i);
        }
        for (int pixel = 0; pixel < BLOCK_PIXELS; pixel++, selectors >>>= 3) {
            boolean decodedZero = (zeroSelectors & (1 << (selectors & 7))) != 0;
            if (decodedZero != (block.get(pixel * PIXEL_BYTES + 3) == 0)) {
                encodeMaskedAlpha(block, output, offset);
                return;
            }
        }
    }

    private static void encodeMaskedAlpha(ByteBuffer block, ByteBuffer output, int offset) {
        // Six-alpha mode has explicit 0 and 255 selectors, freeing both endpoints for partial alpha.
        int low = 255;
        int high = 0;
        for (int pixel = 0; pixel < BLOCK_PIXELS; pixel++) {
            int alpha = Byte.toUnsignedInt(block.get(pixel * PIXEL_BYTES + 3));
            if (alpha > 0 && alpha < 255) {
                low = Math.min(low, alpha);
                high = Math.max(high, alpha);
            }
        }
        long fit = fitMaskedAlpha(block, low, high);
        // For a wide range, also try spacing the positive entries up to the explicit 255 entry.
        int spacedHigh = low + 5 * (255 - low) / 6;
        if (spacedHigh < high) {
            long spacedFit = fitMaskedAlpha(block, low, spacedHigh);
            if ((spacedFit >>> ALPHA_SELECTOR_BITS) < (fit >>> ALPHA_SELECTOR_BITS)) {
                fit = spacedFit;
                high = spacedHigh;
            }
        }
        // The GPU may round interpolants up or down. For the widest ranges use integral steps
        // of 40, retaining the faintest value when possible. 15..215 plus 255 covers 1..255
        // within 20 levels, while selector 6 remains reserved exclusively for zero.
        if ((fit >>> ALPHA_SELECTOR_BITS) >= 20) {
            high = low + 200;
            fit = fitMaskedAlpha(block, low, high);
            if ((fit >>> ALPHA_SELECTOR_BITS) > 20) {
                low = 15;
                high = 215;
                fit = fitMaskedAlpha(block, low, high);
            }
        }
        output.put(offset, (byte) low);
        output.put(offset + 1, (byte) high);
        for (int i = 0; i < ALPHA_SELECTOR_BITS / 8; i++) {
            output.put(offset + 2 + i, (byte) (fit >>> (8 * i)));
        }
    }

    private static long fitMaskedAlpha(ByteBuffer block, int low, int high) {
        // Pack one alpha value per byte to avoid allocating a palette for each block.
        long palette = low | ((long) high << 8) | (255L << 56);
        for (int code = 2; code <= 5; code++) {
            int alpha = ((6 - code) * low + (code - 1) * high) / 5;
            palette |= (long) alpha << (code * 8);
        }
        long selectors = 0;
        int maxError = 0;
        for (int pixel = 0; pixel < BLOCK_PIXELS; pixel++) {
            int alpha = Byte.toUnsignedInt(block.get(pixel * PIXEL_BYTES + 3));
            int bestCode;
            if (alpha == 0) {
                bestCode = 6;
            } else if (alpha == 255) {
                bestCode = 7;
            } else {
                bestCode = 0;
                int bestError = Math.abs(alpha - low);
                for (int code = 1; code < 8; code++) {
                    if (code == 6) continue;
                    int decoded = (int) (palette >>> (code * 8)) & 255;
                    int error = Math.abs(alpha - decoded);
                    if (error < bestError) {
                        bestCode = code;
                        bestError = error;
                    }
                }
                maxError = Math.max(maxError, bestError);
            }
            selectors |= (long) bestCode << (pixel * 3);
        }
        return selectors | ((long) maxError << ALPHA_SELECTOR_BITS);
    }

    /** Owns the native buffer containing the compressed blocks. */
    public static final class Encoded implements AutoCloseable {
        private final boolean hasAlpha;
        private ByteBuffer data;

        private Encoded(boolean hasAlpha, ByteBuffer data) {
            this.hasAlpha = hasAlpha;
            this.data = data;
        }

        public boolean hasAlpha() {
            return hasAlpha;
        }

        /** Returns a read-only view valid until this result is closed. */
        public ByteBuffer data() {
            if (data == null) {
                throw new IllegalStateException("Compressed image has been closed");
            }
            return data.asReadOnlyBuffer();
        }

        @Override
        public void close() {
            if (data != null) {
                memFree(data);
                data = null;
            }
        }
    }
}

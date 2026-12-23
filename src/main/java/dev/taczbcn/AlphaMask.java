package dev.taczbcn;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.mixin.NativeImageAccessor;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** One bit for each pixel whose alpha channel is non-zero. */
public final class AlphaMask {
    private final int width;
    private final int height;
    private final byte[] opaquePixels;
    private final boolean fullyOpaque;

    private AlphaMask(int width, int height, byte[] opaquePixels, boolean fullyOpaque) {
        this.width = width;
        this.height = height;
        this.opaquePixels = opaquePixels;
        this.fullyOpaque = fullyOpaque;
    }

    /** Pack a private decoded RGBA image on its owning worker, before NativeImage.close(). */
    static AlphaMask fromRgba(ByteBuffer rgba, int width, int height) {
        if (width <= 0 || height <= 0 || (long) width * height > rgba.remaining() / 4) {
            throw new IllegalArgumentException("Missing RGBA pixels");
        }
        int pixels = width * height;
        byte[] bits = new byte[(pixels + 7) >>> 3];
        int opaque = 0;
        for (int i = 0; i < bits.length; i++) {
            int packed = 0;
            int start = i << 3;
            int end = Math.min(start + 8, pixels);
            for (int j = start; j < end; j++) {
                if (rgba.get(rgba.position() + (j << 2) + 3) != 0) packed |= 1 << (j - start);
            }
            bits[i] = (byte) packed;
            opaque += Integer.bitCount(packed);
        }
        return new AlphaMask(width, height, opaque == pixels || opaque == 0 ? new byte[0] : bits, opaque == pixels);
    }

    static AlphaMask fromImage(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        long pixels = (long) width * height;
        if (image.format() == NativeImage.Format.RGBA && pixels <= Integer.MAX_VALUE / 4
                && (Object) image instanceof NativeImageAccessor accessor && accessor.taczbcn$getPixels() != 0) {
            return fromRgba(MemoryUtil.memByteBuffer(accessor.taczbcn$getPixels(), (int) pixels * 4), width, height);
        }
        if (pixels <= 0 || pixels > (long) Integer.MAX_VALUE * 8) {
            throw new IllegalArgumentException("Unsupported image size " + width + "x" + height);
        }
        byte[] bits = new byte[(int) ((pixels + 7) >>> 3)];
        long opaque = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((image.getPixelRGBA(x, y) >>> 24) != 0) {
                    long index = (long) y * width + x;
                    bits[(int) (index >>> 3)] |= (byte) (1 << (index & 7));
                    opaque++;
                }
            }
        }
        if (opaque == pixels) return new AlphaMask(width, height, new byte[0], true);
        if (opaque == 0) return new AlphaMask(width, height, new byte[0], false);
        return new AlphaMask(width, height, bits, false);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    int storedBytes() {
        return opaquePixels.length;
    }

    public boolean opaqueAt(int x, int y) {
        if (opaquePixels.length == 0) return fullyOpaque;
        int wrappedX = Math.floorMod(x, width);
        int wrappedY = Math.floorMod(y, height);
        long index = (long) wrappedY * width + wrappedX;
        return (opaquePixels[(int) (index >>> 3)] & (1 << (index & 7))) != 0;
    }

    public boolean shouldCull(int minX, int minY, int maxX, int maxY) {
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                if (opaqueAt(x, y)) return false;
            }
        }
        return true;
    }
}

package dev.taczbcn;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Objects;

import static org.lwjgl.opengl.EXTTextureCompressionS3TC.GL_COMPRESSED_RGBA_S3TC_DXT1_EXT;
import static org.lwjgl.opengl.EXTTextureCompressionS3TC.GL_COMPRESSED_RGBA_S3TC_DXT5_EXT;
import static org.lwjgl.opengl.EXTTextureCompressionS3TC.GL_COMPRESSED_RGB_S3TC_DXT1_EXT;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.GL_TEXTURE_MAX_LEVEL;
import static org.lwjgl.opengl.GL12C.GL_TEXTURE_MAX_LOD;
import static org.lwjgl.opengl.GL12C.GL_TEXTURE_MIN_LOD;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED_IMAGE_SIZE;
import static org.lwjgl.opengl.GL14C.GL_TEXTURE_LOD_BIAS;
import static org.lwjgl.opengl.GL15C.*;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_UNPACK_BUFFER;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

/**
 * Copies a complete image into a private pixel-unpack buffer over multiple frames and then replaces level zero.
 *
 * <p>Construct, step, and close this object on the same thread with a current OpenGL context. The caller must keep
 * the supplied byte array unchanged until {@link #remaining()} reaches zero or this object is closed.</p>
 */
final class StagedUpload implements AutoCloseable {
    private static final int STAGING_CAPACITY = 256 * 1024;

    private final Thread owner = Thread.currentThread();
    private final int width;
    private final int height;
    private final int format;
    private final boolean blur;
    private final boolean clamp;
    private final int totalBytes;
    private byte[] data;
    private ByteBuffer staging;
    private ByteBuffer mapped;
    private int buffer;
    private int copied;
    private boolean complete;
    private boolean closed;

    StagedUpload(byte[] data, int width, int height, int format, boolean blur, boolean clamp) {
        Objects.requireNonNull(data, "data");
        int expected = expectedBytes(width, height, format);
        if (data.length != expected) {
            throw new IllegalArgumentException("Expected " + expected + " bytes for image, got " + data.length);
        }
        this.data = data;
        this.width = width;
        this.height = height;
        this.format = format;
        this.blur = blur;
        this.clamp = clamp;
        this.totalBytes = data.length;
    }

    /**
     * Validates an RGBA8, BC1, BC3, or BC7 payload and returns its level-zero byte count.
     * Compressed sizes round each axis up to a whole four-pixel block.
     */
    static int expectedBytes(int width, int height, int format) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image dimensions must be positive");
        long size;
        if (format == 0) {
            long pixels = (long) width * height;
            if (pixels > Integer.MAX_VALUE / 4L) {
                throw new IllegalArgumentException("Image payload is too large for a Java byte array");
            }
            size = pixels * 4;
        } else if (isBc1(format) || format == GL_COMPRESSED_RGBA_S3TC_DXT5_EXT
                || format == GL_COMPRESSED_RGBA_BPTC_UNORM) {
            long blocks = ((long) width + 3) / 4 * (((long) height + 3) / 4);
            size = blocks * (isBc1(format) ? 8 : 16);
        } else {
            throw new IllegalArgumentException("Unsupported texture format 0x" + Integer.toHexString(format));
        }
        if (size <= 0 || size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Image payload is too large for a Java byte array");
        }
        return (int) size;
    }

    private static boolean isBc1(int format) {
        return format == GL_COMPRESSED_RGB_S3TC_DXT1_EXT || format == GL_COMPRESSED_RGBA_S3TC_DXT1_EXT;
    }

    /** Copies at most {@code maxBytes} into the unpack buffer. Returns true after level zero is uploaded. */
    boolean step(int target, int maxBytes) {
        checkOwner();
        if (closed) throw new IllegalStateException("Upload is closed");
        if (complete) return true;
        if (target <= 0 || maxBytes <= 0) throw new IllegalArgumentException("Target and byte budget must be positive");

        int amount = Math.min(Math.min(maxBytes, STAGING_CAPACITY), totalBytes - copied);
        if (amount <= 0) throw new IllegalStateException("No upload data remains");

        // The private PBO remains mapped while unbound. Intermediate slices need
        // neither a GL call nor a second native copy on the render thread.
        boolean commit = copied + amount == totalBytes;
        if (mapped != null && !commit) {
            mapped.put(data, copied, amount);
            copied += amount;
            return false;
        }

        // Other render passes can leave a stale error. Do not turn that into a synchronous PNG reload.
        for (int i = 0; i < 8 && glGetError() != GL_NO_ERROR; i++) {
            if (i == 7) throw new IllegalStateException("OpenGL context unavailable");
        }
        int oldTexture = commit ? glGetInteger(GL_TEXTURE_BINDING_2D) : 0;
        int oldBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int oldAlignment = commit ? glGetInteger(GL_UNPACK_ALIGNMENT) : 0;
        int oldRowLength = commit ? glGetInteger(GL_UNPACK_ROW_LENGTH) : 0;
        int oldSkipPixels = commit ? glGetInteger(GL_UNPACK_SKIP_PIXELS) : 0;
        int oldSkipRows = commit ? glGetInteger(GL_UNPACK_SKIP_ROWS) : 0;
        try {
            // Placeholder and preview fit in one step. Avoid a PBO allocation and deletion
            // for each one, even if another mod left its own unpack buffer bound.
            if (copied == 0 && commit && format == 0) {
                if (oldBuffer != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                staging = MemoryUtil.memAlloc(amount);
                staging.put(data).flip();
                upload(target, MemoryUtil.memAddress(staging));
                copied = amount;
                complete = true;
                close();
                return true;
            }
            if (buffer == 0) allocateBuffer();

            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffer);
            if (mapped != null) {
                mapped.put(data, copied, amount);
                if (commit) {
                    mapped = null;
                    if (!glUnmapBuffer(GL_PIXEL_UNPACK_BUFFER)) {
                        throw new IllegalStateException("Driver discarded staged pixels");
                    }
                }
            } else {
                staging.clear().limit(amount);
                staging.put(data, copied, amount).flip();
                glBufferSubData(GL_PIXEL_UNPACK_BUFFER, copied, staging);
                checkError("while filling staged upload buffer");
            }
            copied += amount;
            if (copied == totalBytes) {
                upload(target, 0L);
                complete = true;
                close();
                return true;
            }
            return false;
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        } finally {
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, oldBuffer);
            if (commit) {
                glPixelStorei(GL_UNPACK_ALIGNMENT, oldAlignment);
                glPixelStorei(GL_UNPACK_ROW_LENGTH, oldRowLength);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS, oldSkipPixels);
                glPixelStorei(GL_UNPACK_SKIP_ROWS, oldSkipRows);
                glBindTexture(GL_TEXTURE_2D, oldTexture);
            }
        }
    }

    private void allocateBuffer() {
        buffer = glGenBuffers();
        if (buffer == 0) throw new IllegalStateException("Could not create pixel-unpack buffer");
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffer);
        glBufferData(GL_PIXEL_UNPACK_BUFFER, (long) totalBytes, GL_STREAM_DRAW);
        checkError("while allocating staged upload buffer");
        if (glGetBufferParameteri(GL_PIXEL_UNPACK_BUFFER, GL_BUFFER_SIZE) != totalBytes) {
            throw new IllegalStateException("Driver allocated an unexpected unpack-buffer size");
        }
        mapped = glMapBufferRange(GL_PIXEL_UNPACK_BUFFER, 0, totalBytes,
                GL_MAP_WRITE_BIT | GL_MAP_INVALIDATE_BUFFER_BIT);
        if (mapped == null) {
            // A contiguous mapping may be unavailable. Keep the chunked fallback.
            glGetError();
            staging = MemoryUtil.memAlloc(Math.min(totalBytes, STAGING_CAPACITY));
        }
    }

    private void upload(int target, long pixels) {
        if (!glIsTexture(target)) throw new IllegalArgumentException("Upload target is not a texture");
        glBindTexture(GL_TEXTURE_2D, target);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);

        if (format == 0) {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        } else {
            glCompressedTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, totalBytes, 0L);
        }
        checkError("while uploading staged image");
        if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != width
                || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT) != height) {
            throw new IllegalStateException("Driver allocated an unexpected image size");
        }
        if (format == 0) {
            if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT) != GL_RGBA8
                    || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED) != GL_FALSE) {
                throw new IllegalStateException("Driver allocated an unexpected RGBA8 image");
            }
        } else if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED) != GL_TRUE
                || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT) != format
                || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE) != totalBytes) {
            throw new IllegalStateException("Driver allocated an unexpected compressed image");
        }

        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_LOD, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LOD, 0);
        glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_LOD_BIAS, 0.0f);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, blur ? GL_LINEAR : GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, blur ? GL_LINEAR : GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT);
        checkError("while setting staged image parameters");
    }

    private static void checkError(String operation) {
        int error = glGetError();
        if (error != GL_NO_ERROR) {
            throw new IllegalStateException(operation + ": OpenGL error 0x" + Integer.toHexString(error));
        }
    }

    int remaining() {
        return Math.max(0, totalBytes - copied);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Staged upload must stay on its creating thread");
        }
    }

    @Override
    public void close() {
        checkOwner();
        if (closed) return;
        closed = true;
        if (buffer != 0) {
            // Deleting a cancelled PBO implicitly unmaps its storage.
            mapped = null;
            glDeleteBuffers(buffer);
            buffer = 0;
        }
        if (staging != null) {
            MemoryUtil.memFree(staging);
            staging = null;
        }
        data = null;
    }
}

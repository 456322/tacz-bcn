package dev.taczbcn;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.glGetCompressedTexImage;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

/**
 * Encodes a texture with a private, non-shared OpenGL context.
 *
 * Create and close this object on the thread that owns GLFW's windows.
 * Encode from one dedicated worker thread only. The result is a complete
 * BC7 level which the main context can upload after the worker has returned.
 */
final class OffscreenEncoder {
    private final long window;
    private final Thread windowThread;
    private final GLCapabilities capabilities;
    private volatile boolean closed;
    private Thread encoderThread;

    private OffscreenEncoder(long window, Thread windowThread, GLCapabilities capabilities) {
        this.window = window;
        this.windowThread = windowThread;
        this.capabilities = capabilities;
    }

    /** Creates a hidden context with no sharing, preserving the current context and LWJGL capabilities. */
    static OffscreenEncoder create() {
        long previous = glfwGetCurrentContext();
        if (previous == 0) return null;

        GLCapabilities previousCapabilities;
        try {
            previousCapabilities = GL.getCapabilities();
        } catch (IllegalStateException unavailable) {
            return null;
        }
        if (!(previousCapabilities.OpenGL42 || previousCapabilities.GL_ARB_texture_compression_bptc)) return null;

        int oldVisible = glfwGetWindowAttrib(previous, GLFW_VISIBLE);
        int major = glfwGetWindowAttrib(previous, GLFW_CONTEXT_VERSION_MAJOR);
        int minor = glfwGetWindowAttrib(previous, GLFW_CONTEXT_VERSION_MINOR);

        long hidden = 0;
        GLCapabilities hiddenCapabilities = null;
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, major);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, minor);
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            hidden = glfwCreateWindow(16, 16, "TaCZ BCn encoder", 0, 0);
            if (hidden == 0) return null;

            glfwMakeContextCurrent(hidden);
            hiddenCapabilities = GL.createCapabilities();
            if (!(hiddenCapabilities.OpenGL42 || hiddenCapabilities.GL_ARB_texture_compression_bptc)) {
                glfwMakeContextCurrent(0);
                glfwDestroyWindow(hidden);
                hidden = 0;
                return null;
            }
            return new OffscreenEncoder(hidden, Thread.currentThread(), hiddenCapabilities);
        } catch (RuntimeException | LinkageError failure) {
            if (hidden != 0) {
                glfwMakeContextCurrent(0);
                glfwDestroyWindow(hidden);
            }
            return null;
        } finally {
            // GLFW stores these values as global creation hints. Restore them to
            // the attributes of the game window before any other window is made.
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, major);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, minor);
            glfwWindowHint(GLFW_VISIBLE, oldVisible);
            glfwMakeContextCurrent(previous);
            GL.setCapabilities(previousCapabilities);
        }
    }

    /** Returns driver-compressed bytes, or null when preserving transparent mask pixels failed. */
    byte[] encode(ByteBuffer rgba, int width, int height, boolean protectAlpha) {
        return encode(rgba, width, height, protectAlpha, () -> false);
    }

    byte[] encode(ByteBuffer rgba, int width, int height, boolean protectAlpha, BooleanSupplier cancelled) {
        if (closed) throw new IllegalStateException("Offscreen encoder is closed");
        if (rgba == null || !rgba.isDirect() || width <= 0 || height <= 0
                || (long) width * height * 4 != rgba.remaining()) {
            throw new IllegalArgumentException("Expected a direct, tightly packed RGBA image");
        }
        Thread current = Thread.currentThread();
        if (encoderThread == null) encoderThread = current;
        else if (encoderThread != current) throw new IllegalStateException("Encoder must use one worker thread");
        if (glfwGetCurrentContext() != 0) {
            throw new IllegalStateException("Encoder worker already owns an OpenGL context");
        }

        GLCapabilities previousCapabilities = null;
        boolean hadCapabilities = true;
        try {
            previousCapabilities = GL.getCapabilities();
        } catch (IllegalStateException none) {
            hadCapabilities = false;
        }

        int texture = 0;
        try {
            glfwMakeContextCurrent(window);
            if (glfwGetCurrentContext() != window) {
                throw new IllegalStateException("Could not bind the encoder context");
            }
            GL.setCapabilities(capabilities);
            clearErrors();
            texture = glGenTextures();
            if (texture == 0) throw new IllegalStateException("Cannot allocate an offscreen texture");
            glBindTexture(GL_TEXTURE_2D, texture);
            // Even non-shared contexts can serialize on a driver lock. Encode a few block rows
            // per call and give the game a chance to submit its own GL commands between strips.
            int rows = Math.min(height, Math.max(4, (65536 / width) & ~3));
            int bytesPerBlockRow = ((width + 3) / 4) * 16;
            byte[] result = new byte[StagedUpload.expectedBytes(width, height, GL_COMPRESSED_RGBA_BPTC_UNORM)];
            ByteBuffer output = MemoryUtil.memAlloc(bytesPerBlockRow * ((rows + 3) / 4));
            try {
                for (int y = 0; y < height; y += rows) {
                    if (cancelled.getAsBoolean() || current.isInterrupted()) return null;
                    int count = Math.min(rows, height - y);
                    ByteBuffer input = rgba.slice(rgba.position() + width * y * 4, width * count * 4);
                    int bytes = BcnUpload.uploadBc7(input, width, count, false, false);
                    if (protectAlpha && !BcnUpload.preservesMask(input)) return null;
                    output.clear().limit(bytes);
                    glGetCompressedTexImage(GL_TEXTURE_2D, 0, output);
                    checkErrors("BC7 readback");
                    output.get(result, (y / 4) * bytesPerBlockRow, bytes);
                    if (y + rows < height) java.util.concurrent.locks.LockSupport.parkNanos(150_000L);
                }
                return result;
            } finally {
                MemoryUtil.memFree(output);
            }
        } finally {
            if (texture != 0) {
                glBindTexture(GL_TEXTURE_2D, 0);
                glDeleteTextures(texture);
            }
            glfwMakeContextCurrent(0);
            if (hadCapabilities) GL.setCapabilities(previousCapabilities);
            else GL.setCapabilities(null);
        }
    }

    void close() {
        if (closed) return;
        if (Thread.currentThread() != windowThread) {
            throw new IllegalStateException("Destroy the encoder on the GLFW window thread");
        }
        if (glfwGetCurrentContext() == window) {
            throw new IllegalStateException("Stop and detach the encoder worker before closing it");
        }
        closed = true;
        glfwDestroyWindow(window);
    }

    private static void clearErrors() {
        for (int i = 0; i < 32 && glGetError() != GL_NO_ERROR; i++) {
            // Isolate errors left in this private context by a driver.
        }
    }

    private static void checkErrors(String operation) {
        int error = glGetError();
        if (error != GL_NO_ERROR) {
            throw new IllegalStateException(operation + " failed with GL error 0x" + Integer.toHexString(error));
        }
    }
}

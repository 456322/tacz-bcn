package dev.taczbcn;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED_IMAGE_SIZE;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_INTERNAL_FORMAT;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;
import static org.lwjgl.system.MemoryUtil.memAlloc;
import static org.lwjgl.system.MemoryUtil.memFree;

/** Real-driver check for a separate BC7 context and its compressed readback path. */
final class OffscreenEncoderCheck {
    private OffscreenEncoderCheck() {}

    static void run() throws Exception {
        long mainWindow = glfwGetCurrentContext();
        assertNotEquals("GPU check needs a current context", 0L, mainWindow);
        GLCapabilities mainCapabilities = GL.getCapabilities();
        int mainVisible = glfwGetWindowAttrib(mainWindow, GLFW_VISIBLE);
        if (!(mainCapabilities.OpenGL42 || mainCapabilities.GL_ARB_texture_compression_bptc)) return;

        ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "tacz-bcn-gpu-check");
            thread.setDaemon(true);
            return thread;
        });
        List<OffscreenEncoder> openEncoders = new ArrayList<>();
        try {
            for (int cycle = 0; cycle < 2; cycle++) {
                OffscreenEncoder encoder = OffscreenEncoder.create();
                assertNotNull("offscreen BC7 context was not available", encoder);
                openEncoders.add(encoder);
                assertEquals(mainWindow, glfwGetCurrentContext());
                assertSame(mainCapabilities, GL.getCapabilities());
                assertEquals(mainVisible, glfwGetWindowAttrib(mainWindow, GLFW_VISIBLE));

                byte[] compressed;
                ByteBuffer rgba = sampleImage();
                try {
                    var work = worker.submit(() -> {
                        try {
                            encoder.encode(ByteBuffer.allocateDirect(1), 1, 1, false);
                            fail("Expected malformed image to be rejected");
                        } catch (IllegalArgumentException expected) {
                            assertEquals(0L, glfwGetCurrentContext());
                        }
                        byte[] result = encoder.encode(rgba, 8, 8, true);
                        assertEquals(0L, glfwGetCurrentContext());
                        return result;
                    });
                    compressed = work.get(30, TimeUnit.SECONDS);
                } finally {
                    memFree(rgba);
                }
                assertNotNull("BC7 changed a transparent culling-mask pixel", compressed);
                assertEquals(8 * 8 / 16 * 16, compressed.length);
                assertEquals(mainWindow, glfwGetCurrentContext());
                assertSame(mainCapabilities, GL.getCapabilities());

                int restored = restoreAndCheck(compressed);
                glDeleteTextures(restored);
                assertEquals(mainWindow, glfwGetCurrentContext());
                assertSame(mainCapabilities, GL.getCapabilities());

                encoder.close();
                openEncoders.remove(encoder);
            }
        } finally {
            worker.shutdownNow();
            assertTrue("GPU check worker did not stop", worker.awaitTermination(10, TimeUnit.SECONDS));
            for (OffscreenEncoder encoder : openEncoders) encoder.close();
            assertEquals(mainWindow, glfwGetCurrentContext());
            assertSame(mainCapabilities, GL.getCapabilities());
        }
        System.out.println("Offscreen BC7 worker, readback, restore, restart and cleanup passed");
    }

    private static ByteBuffer sampleImage() {
        ByteBuffer rgba = memAlloc(8 * 8 * 4);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                rgba.put((byte) (x * 29));
                rgba.put((byte) (y * 31));
                rgba.put((byte) ((x + y) * 17));
                rgba.put((byte) ((x + y) % 3 == 0 ? 0 : 255));
            }
        }
        return rgba.flip();
    }

    private static int restoreAndCheck(byte[] compressed) {
        ByteBuffer blocks = memAlloc(compressed.length);
        int texture = glGenTextures();
        try {
            assertNotEquals("Could not allocate the destination texture", 0, texture);
            blocks.put(compressed).flip();
            glBindTexture(GL_TEXTURE_2D, texture);
            BcnUpload.restore(blocks, GL_COMPRESSED_RGBA_BPTC_UNORM, 8, 8, false, false);
            assertEquals(GL_TRUE, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED));
            assertEquals(GL_COMPRESSED_RGBA_BPTC_UNORM,
                    glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT));
            assertEquals(compressed.length,
                    glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE));
            assertEquals(GL_NO_ERROR, glGetError());
            return texture;
        } catch (RuntimeException | AssertionError failure) {
            glDeleteTextures(texture);
            throw failure;
        } finally {
            glBindTexture(GL_TEXTURE_2D, 0);
            memFree(blocks);
        }
    }
}

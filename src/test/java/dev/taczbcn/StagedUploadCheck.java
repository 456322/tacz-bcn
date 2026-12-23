package dev.taczbcn;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.junit.Assert.*;
import static org.lwjgl.opengl.GL21C.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

final class StagedUploadCheck {
    static void run() {
        int original = glGetInteger(GL_TEXTURE_BINDING_2D);
        int target = glGenTextures(), other = glGenBuffers();
        try {
            glBindTexture(GL_TEXTURE_2D, target);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
            glBindTexture(GL_TEXTURE_2D, original);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 8);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 2);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, other);
            byte[] tiny = {1, 2, 3, 4};
            try (var direct = new StagedUpload(tiny, 1, 1, 0, false, false)) {
                assertTrue(direct.step(target, 4));
                assertEquals(0, direct.remaining());
                assertEquals(original, glGetInteger(GL_TEXTURE_BINDING_2D));
                assertEquals(other, glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING));
                assertEquals(8, glGetInteger(GL_UNPACK_ALIGNMENT));
                assertEquals(2, glGetInteger(GL_UNPACK_SKIP_ROWS));
                glBindTexture(GL_TEXTURE_2D, target);
                ByteBuffer pixel = ByteBuffer.allocateDirect(4);
                glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
                assertEquals(ByteBuffer.wrap(tiny), pixel);
                glBindTexture(GL_TEXTURE_2D, original);
            }
            byte[] pixels = new byte[257 * 257 * 4];
            new Random(49).nextBytes(pixels);
            try (var abort = new StagedUpload(pixels, 257, 257, 0, true, false)) {
                assertFalse(abort.step(target, 6000));
            }
            try (var transfer = new StagedUpload(pixels, 257, 257, 0, true, false)) {
                int steps = 0;
                while (!transfer.step(target, 65536)) {
                    assertTrue(++steps <= 5);
                    assertEquals(original, glGetInteger(GL_TEXTURE_BINDING_2D));
                    assertEquals(other, glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING));
                    glBindTexture(GL_TEXTURE_2D, target);
                    assertEquals(1, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH));
                    glBindTexture(GL_TEXTURE_2D, original);
                }
                assertEquals(4, steps);
            }
            assertEquals(8, glGetInteger(GL_UNPACK_ALIGNMENT));
            assertEquals(2, glGetInteger(GL_UNPACK_SKIP_ROWS));
            assertEquals(other, glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING));
            glBindTexture(GL_TEXTURE_2D, target);
            ByteBuffer result = ByteBuffer.allocateDirect(pixels.length);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, result);
            assertEquals(ByteBuffer.wrap(pixels), result);
            if (BcnUpload.supportsBc7()) {
                byte[] blocks = new byte[64];
                try (var compressed = new StagedUpload(blocks, 5, 7, GL_COMPRESSED_RGBA_BPTC_UNORM, false, true)) {
                    assertFalse(compressed.step(target, 31));
                    assertTrue(compressed.step(target, 33));
                }
                assertEquals(64, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE));
                assertEquals(5, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH));
                assertEquals(7, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT));
            }
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glBindTexture(GL_TEXTURE_2D, original);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glDeleteTextures(target);
            glDeleteBuffers(other);
        }
        System.out.println("Staged upload, cancellation, exact RGBA, nonaligned BC7 and GL state passed");
    }
}

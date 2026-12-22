package dev.taczbcn;

import org.junit.Test;

import static org.junit.Assert.*;
import static org.lwjgl.opengl.EXTTextureCompressionS3TC.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

public class StagedUploadTest {
    @Test
    public void computesUncompressedAndCompressedPayloadSizesIncludingEdgeBlocks() {
        assertEquals(4, StagedUpload.expectedBytes(1, 1, 0));
        assertEquals(140, StagedUpload.expectedBytes(5, 7, 0));
        assertEquals(8, StagedUpload.expectedBytes(4, 4, GL_COMPRESSED_RGB_S3TC_DXT1_EXT));
        assertEquals(32, StagedUpload.expectedBytes(5, 7, GL_COMPRESSED_RGBA_S3TC_DXT1_EXT));
        assertEquals(64, StagedUpload.expectedBytes(5, 7, GL_COMPRESSED_RGBA_S3TC_DXT5_EXT));
        assertEquals(64, StagedUpload.expectedBytes(5, 7, GL_COMPRESSED_RGBA_BPTC_UNORM));
    }

    @Test
    public void rejectsInvalidDimensionsFormatsAndOverflow() {
        assertInvalid(() -> StagedUpload.expectedBytes(0, 1, 0));
        assertInvalid(() -> StagedUpload.expectedBytes(1, -1, 0));
        assertInvalid(() -> StagedUpload.expectedBytes(1, 1, 0x1234));
        assertInvalid(() -> StagedUpload.expectedBytes(Integer.MAX_VALUE, Integer.MAX_VALUE, 0));
        assertInvalid(() -> StagedUpload.expectedBytes(Integer.MAX_VALUE, Integer.MAX_VALUE,
                GL_COMPRESSED_RGBA_BPTC_UNORM));
    }

    @Test
    public void constructorValidatesPayloadWithoutCreatingGlResources() {
        StagedUpload rgba = new StagedUpload(new byte[140], 5, 7, 0, false, true);
        assertEquals(140, rgba.remaining());
        assertInvalid(() -> new StagedUpload(new byte[139], 5, 7, 0, false, true));
        assertInvalid(() -> new StagedUpload(new byte[32], 5, 7, GL_COMPRESSED_RGBA_S3TC_DXT5_EXT,
                false, true));
    }

    private static void assertInvalid(Runnable action) {
        try {
            action.run();
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // Expected validation failure.
        }
    }
}

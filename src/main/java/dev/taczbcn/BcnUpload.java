package dev.taczbcn;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.opengl.EXTTextureCompressionS3TC.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.*;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL14C.GL_TEXTURE_LOD_BIAS;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_PACK_BUFFER_BINDING;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

final class BcnUpload {
    private BcnUpload() {}

    static boolean supportsBc7() {
        var caps = GL.getCapabilities();
        return caps.OpenGL42 || caps.GL_ARB_texture_compression_bptc;
    }

    static int uploadBc7(ByteBuffer pixels, int width, int height, boolean blur, boolean clamp) {
        if (!supportsBc7() || glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) != 0
                || pixels.remaining() != 4L * width * height) {
            throw new IllegalStateException("BC7 encoder unavailable or invalid pixel source");
        }
        int row = glGetInteger(GL_UNPACK_ROW_LENGTH), skip = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        int lines = glGetInteger(GL_UNPACK_SKIP_ROWS), alignment = glGetInteger(GL_UNPACK_ALIGNMENT);
        int hint = glGetInteger(GL_TEXTURE_COMPRESSION_HINT);
        try {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glHint(GL_TEXTURE_COMPRESSION_HINT, GL_NICEST);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_COMPRESSED_RGBA_BPTC_UNORM, width, height, 0,
                    GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            return verify(GL_COMPRESSED_RGBA_BPTC_UNORM, ((width + 3) / 4) * ((height + 3) / 4) * 16, blur, clamp);
        } finally {
            glHint(GL_TEXTURE_COMPRESSION_HINT, hint);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skip);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, lines);
            glPixelStorei(GL_UNPACK_ALIGNMENT, alignment);
        }
    }

    // Accelerated Rendering treats zero alpha as a culling mask. Some drivers round alpha to zero.
    static boolean preservesMask(ByteBuffer rgba) {
        if (glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING) != 0 || glGetInteger(GL_PACK_SKIP_ROWS) != 0
                || glGetInteger(GL_PACK_SKIP_PIXELS) != 0 || glGetInteger(GL_PACK_ROW_LENGTH) != 0) return false;
        int alignment = glGetInteger(GL_PACK_ALIGNMENT);
        ByteBuffer actual = MemoryUtil.memAlloc(rgba.remaining());
        try {
            glPixelStorei(GL_PACK_ALIGNMENT, 4);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, actual);
            if (glGetError() != GL_NO_ERROR) return false;
            for (int i = 3; i < actual.capacity(); i += 4) {
                if ((rgba.get(rgba.position() + i) == 0) != (actual.get(i) == 0)) return false;
            }
            return true;
        } finally {
            glPixelStorei(GL_PACK_ALIGNMENT, alignment);
            MemoryUtil.memFree(actual);
        }
    }

    static void restore(ByteBuffer blocks, int format, int width, int height, boolean blur, boolean clamp) {
        if (glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) != 0) throw new IllegalStateException("Unpack PBO active");
        glCompressedTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, blocks);
        verify(format, blocks.remaining(), blur, clamp);
    }

    /** Upload one complete SimpleTexture level and return its driver-reported payload size. */
    static int uploadBound(BcnEncoder.Encoded blocks, int width, int height, boolean blur, boolean clamp) {
        if (glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) != 0) {
            throw new IllegalStateException("A pixel unpack buffer is bound");
        }
        ByteBuffer data = blocks.data();
        int format = blocks.hasAlpha() ? GL_COMPRESSED_RGBA_S3TC_DXT5_EXT : GL_COMPRESSED_RGB_S3TC_DXT1_EXT;
        glCompressedTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, data);
        return verify(format, data.remaining(), blur, clamp);
    }

    private static int verify(int format, int expected, boolean blur, boolean clamp) {
        int error = glGetError();
        if (error != GL_NO_ERROR || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED) == GL_FALSE
                || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT) != format) {
            throw new IllegalStateException("Compressed upload rejected, GL error 0x" + Integer.toHexString(error));
        }
        int bytes = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE);
        if (bytes != expected) {
            throw new IllegalStateException("Unexpected compressed size " + bytes + ", expected " + expected);
        }

        // Match TextureUtil.prepareImage(id, 0, ...) and NativeImage.upload without mipmaps.
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_LOD, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LOD, 0);
        glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_LOD_BIAS, 0.0f);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, blur ? GL_LINEAR : GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, blur ? GL_LINEAR : GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT);
        return bytes;
    }
}

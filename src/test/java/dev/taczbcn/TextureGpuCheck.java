package dev.taczbcn;

import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import static org.junit.Assert.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_COMPRESSED_IMAGE_SIZE;
import static org.lwjgl.stb.STBImage.*;

/** Optional real-driver verification. No Minecraft instance or world is opened. */
public final class TextureGpuCheck {
    public static void main(String[] args) throws Exception {
        assertTrue("GLFW initialization failed", glfwInit());
        try {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            long window = glfwCreateWindow(64, 64, "TaCZ BCn test", 0, 0);
            assertNotEquals("No OpenGL context", 0L, window);
            glfwMakeContextCurrent(window);
            assertTrue("Driver has no S3TC support", GL.createCapabilities().GL_EXT_texture_compression_s3tc);
            System.out.println("GPU: " + glGetString(GL_RENDERER));
            int texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            checkOpaqueTexture();
            checkCullingMask();
            checkShaderInputs(texture);
            checkCompressionPolicy();
            if (BcnUpload.supportsBc7()) checkBc7ShaderInput(texture);
            OffscreenEncoderCheck.run();
            StagedUploadCheck.run();
            checkPack(Path.of(args[0]));
            glDeleteTextures(texture);
        } finally {
            glfwTerminate();
        }
    }

    private static void checkShaderInputs(int base) {
        int normal = glGenTextures(), specular = glGenTextures();
        try {
            solidMap(normal, 0x80a0fbc0);
            solidMap(specular, 0x3456789a);
            glBindTexture(GL_TEXTURE_2D, base);
            for (int color : new int[]{0xff0000ff, 0xff000080}) {
                ByteBuffer source = ByteBuffer.allocateDirect(4 * 4 * 4);
                while (source.hasRemaining()) source.putInt(color);
                try (var blocks = BcnEncoder.encode(source.flip(), 4, 4)) {
                    BcnUpload.uploadBound(blocks, 4, 4, false, false);
                    assertArrayEquals(new int[]{color, 0x80a0fbc0, 0x3456789a},
                            ShaderInputCheck.sample(base, normal, specular));
                }
            }
            System.out.println("GLSL sampling passed for BC1 and BC3 with normal and specular maps");
        } finally {
            glDeleteTextures(normal);
            glDeleteTextures(specular);
            glBindTexture(GL_TEXTURE_2D, base);
        }
    }

    private static void checkCompressionPolicy() {
        assertFalse("512 x 512 textures stay RGBA",
                TexturePolicy.compressible(512, 512, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertTrue("1024 x 512 textures use a compressed path",
                TexturePolicy.compressible(1024, 512, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertTrue("512 x 1024 textures use a compressed path",
                TexturePolicy.compressible(512, 1024, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertFalse("Tiny textures stay RGBA even when one axis is large",
                TexturePolicy.compressible(2, 4096, TexturePolicy.DEFAULT_MIN_PIXELS));
    }

    private static void checkBc7ShaderInput(int base) {
        int normal = glGenTextures(), specular = glGenTextures();
        try {
            solidMap(normal, 0x80a0fbc0);
            solidMap(specular, 0x3456789a);
            glBindTexture(GL_TEXTURE_2D, base);
            ByteBuffer source = ByteBuffer.allocateDirect(1024 * 1024 * 4);
            while (source.hasRemaining()) source.putInt(0xff0000ff);
            source.flip();
            int bytes = BcnUpload.uploadBc7(source, 1024, 1024, false, false);
            assertEquals(1024, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH));
            assertTrue("BC7 must be uploaded in a compressed format",
                    glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED) != GL_FALSE);
            assertEquals(bytes, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE));
            assertEquals(0x8E8C, glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT));
            assertEquals(1024 * 1024, bytes);
            int[] samples = ShaderInputCheck.sample(base, normal, specular);
            for (int shift = 0; shift < 32; shift += 8) {
                assertEquals((0xff0000ff >>> shift) & 255, (samples[0] >>> shift) & 255, 2.0);
            }
            assertEquals(0x80a0fbc0, samples[1]);
            assertEquals(0x3456789a, samples[2]);
            System.out.println("GLSL sampling passed for 1024 x 1024 BC7 color with RGBA normal/specular maps");
        } finally {
            glDeleteTextures(normal);
            glDeleteTextures(specular);
            glBindTexture(GL_TEXTURE_2D, base);
        }
    }

    private static void solidMap(int id, int rgba) {
        glBindTexture(GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                ByteBuffer.allocateDirect(4).putInt(rgba).flip());
    }

    // Accelerated Rendering culls a face when all sampled alpha values are zero.
    private static void checkCullingMask() {
        ByteBuffer source = ByteBuffer.allocateDirect(4 * 4 * 4);
        for (int alpha : new int[]{0, 1, 2, 255, 5, 17, 32, 250, 0, 0, 1, 7, 200, 190, 180, 127}) {
            source.putInt(0xff802000 | alpha);
        }
        try (var blocks = BcnEncoder.encode(source.flip(), 4, 4)) {
            assertEquals(16, BcnUpload.uploadBound(blocks, 4, 4, false, false));
            ByteBuffer decoded = ByteBuffer.allocateDirect(source.capacity());
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, decoded);
            for (int i = 3; i < decoded.capacity(); i += 4) {
                assertEquals("Mesh alpha at pixel " + i / 4, source.get(i) == 0, decoded.get(i) == 0);
            }
        }
    }

    private static void checkOpaqueTexture() {
        ByteBuffer red = ByteBuffer.allocateDirect(5 * 7 * 4);
        while (red.hasRemaining()) red.putInt(0xff0000ff);
        try (var blocks = BcnEncoder.encode(red.flip(), 5, 7)) {
            assertFalse(blocks.hasAlpha());
            assertEquals(32, BcnUpload.uploadBound(blocks, 5, 7, true, true));
            assertEquals(GL_LINEAR, glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER));
            assertEquals(GL_CLAMP_TO_EDGE, glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S));
            ByteBuffer decoded = ByteBuffer.allocateDirect(red.capacity());
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, decoded);
            assertEquals(red, decoded);
        }
    }

    private static void checkPack(Path assets) throws IOException {
        Map<ResourceLocation, Set<ResourceLocation>> models = new HashMap<>();
        try (var displays = Files.walk(assets.resolve("display"))) {
            for (Path path : displays.filter(Files::isRegularFile).toList()) {
                if (MeshTextureIndex.isDisplay(assets.relativize(path).toString().replace('\\', '/'))) {
                    try (var reader = Files.newBufferedReader(path)) {
                        MeshTextureIndex.collectDisplay(reader, new HashSet<>(), models);
                    }
                }
            }
        }
        long raw = 0, stored = 0, bc7Bytes = 0, fallbackBytes = 0;
        int bc7 = 0, bc1 = 0, bc3 = 0, rgba = 0;
        long hudRaw = 0, hudStored = 0;
        int hudCount = 0, nonAlignedHudCount = 0;
        int[] w = new int[1], h = new int[1], channels = new int[1];
        try (var paths = Files.walk(assets.resolve("textures"))) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                String name = assets.relativize(file).toString().replace('\\', '/');
                boolean hud = TexturePolicy.isHudTexture(name);
                if (!hud && !TexturePolicy.isModelTexture(name)) continue;
                ByteBuffer image = stbi_load(file.toString(), w, h, channels, 4);
                assertNotNull(name, image);
                try {
                    if ((long) w[0] * h[0] < TexturePolicy.DEFAULT_MIN_PIXELS) continue;
                    int originalBytes = image.remaining();
                    raw += originalBytes;
                    boolean compress = TexturePolicy.compressible(w[0], h[0], TexturePolicy.DEFAULT_MIN_PIXELS);
                    if (compress) {
                        var id = ResourceLocation.tryBuild("tacz", name);
                        for (var model : models.getOrDefault(id, Set.of())) {
                            Path path = assets.resolve("geo_models").resolve(model.getPath() + ".json");
                            if (!Files.isRegularFile(path)) continue;
                            var counts = PixelArt.count(JsonParser.parseString(Files.readString(path)).getAsJsonObject(), w[0], h[0]);
                            System.out.println(name + " " + counts);
                            if (counts.protectedMap()) compress = false;
                        }
                    }
                    if (!compress) {
                        rgba++;
                        stored += originalBytes;
                        if (hud) {
                            hudCount++;
                            hudRaw += originalBytes;
                            hudStored += originalBytes;
                        }
                        continue;
                    }
                    int bytes;
                    if (BcnUpload.supportsBc7()) {
                        bytes = BcnUpload.uploadBc7(image, w[0], h[0], false, false);
                        assertEquals("BC7 internal format", 0x8E8C,
                                glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT));
                        bc7++;
                        bc7Bytes += bytes;
                    } else {
                        try (var blocks = BcnEncoder.encode(image, w[0], h[0], hud)) {
                            bytes = BcnUpload.uploadBound(blocks, w[0], h[0], false, false);
                            if (blocks.hasAlpha()) bc3++; else bc1++;
                            checkAlpha(name, image);
                        }

                        fallbackBytes += bytes;
                    }
                    stored += bytes;
                    if (hud) {
                        hudCount++;
                        hudRaw += originalBytes;
                        hudStored += bytes;
                        if (w[0] % 4 != 0 || h[0] % 4 != 0) nonAlignedHudCount++;
                    }
                } finally {
                    stbi_image_free(image);
                }
            }
        }
        assertTrue(raw > stored && stored > 0);
        assertEquals(GL_NEAREST, glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER));
        assertEquals(GL_REPEAT, glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S));
        System.out.printf(Locale.ROOT,
                "Default pack: BC7=%d (%d bytes) fallback BC1=%d BC3=%d (%d bytes) RGBA=%d, RGBA8=%d bytes, stored=%d bytes, saved %.2f%%%n",
                bc7, bc7Bytes, bc1, bc3, fallbackBytes, rgba, raw, stored, 100.0 * (raw - stored) / raw);
        assertTrue("No eligible default HUD textures found", hudCount > 0);
        assertTrue("HUDs must not grow", hudStored <= hudRaw);
        System.out.printf(Locale.ROOT, "HUDs: count=%d, compressed non-4-aligned=%d, RGBA8=%d bytes, stored=%d bytes, saved %.2f%%%n",
                hudCount, nonAlignedHudCount, hudRaw, hudStored, 100.0 * (hudRaw - hudStored) / hudRaw);
    }

    private static void checkAlpha(String name, ByteBuffer original) {
        ByteBuffer decoded = MemoryUtil.memAlloc(original.remaining());
        try {
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, decoded);
            assertEquals(name, GL_NO_ERROR, glGetError());
            for (int i = 3; i < decoded.remaining(); i += 4) {
                int alpha = Byte.toUnsignedInt(original.get(i));
                int actual = Byte.toUnsignedInt(decoded.get(i));
                if (alpha == 0 || alpha == 255) assertEquals(name, alpha, actual);
                else assertTrue(name, actual > 0 && Math.abs(alpha - actual) <= 20);
            }
        } finally {
            MemoryUtil.memFree(decoded);
        }
    }
}

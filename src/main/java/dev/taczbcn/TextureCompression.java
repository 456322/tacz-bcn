package dev.taczbcn;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.taczbcn.mixin.NativeImageAccessor;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.EXTTextureCompressionS3TC.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

public final class TextureCompression {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean loggedFirstUpload;
    private static boolean loggedBc7Failure;

    private TextureCompression() {}

    public static boolean tryUpload(AbstractTexture texture, ResourceLocation id, NativeImage image,
                                    boolean blur, boolean clamp) {
        TextureStreaming.forget(texture);
        if (!TexturePolicy.streamable(image.getWidth(), image.getHeight())) return false;
        String path = id.getPath();
        boolean hud = TexturePolicy.isHudTexture(path);
        boolean model = PackTextures.isCandidate(id);
        if (!TaczBcn.CONFIG.isLoaded() || !TaczBcn.ENABLED.get()
                || (!hud && !model && !TexturePolicy.streamOnly(path) && !MeshTextureIndex.isAddonTexture(id))
                || !PackTextures.isGunPack(id)) return false;
        int w = image.getWidth(), h = image.getHeight();
        long bytes = 4L * w * h;
        if (!AsyncTextures.vanillaFallback() && (model || (hud && TaczBcn.COMPRESS_HUD.get())) && image.format() == NativeImage.Format.RGBA
                && TexturePolicy.compressible(w, h, TaczBcn.MIN_PIXELS.get()) && bytes <= Integer.MAX_VALUE
                && !MeshTextureIndex.pixelArt(id, w, h)) {
            try {
                long address = ((NativeImageAccessor) (Object) image).taczbcn$getPixels();
                if (address != 0 && compress(texture, id, MemoryUtil.memByteBuffer(address, (int) bytes),
                        w, h, blur, clamp, hud)) return true;
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("TaCZ BCn failed for {}, falling back to vanilla upload", id, failure);
            }
        }
        // Vanilla SimpleTexture allocates an RGBA8 level even for an RGB source.
        TextureStreaming.uploaded(texture, id, bytes);
        return false;
    }

    private static boolean compress(AbstractTexture texture, ResourceLocation id, ByteBuffer rgba,
                                    int w, int h, boolean blur, boolean clamp, boolean hud) {
        GlStateManager._bindTexture(texture.getId());
        if (TaczBcn.PREFER_BC7.get() && BcnUpload.supportsBc7()) {
            try {
                int bytes = BcnUpload.uploadBc7(rgba, w, h, blur, clamp);
                if (!Platform.isLoaded("acceleratedrendering") || BcnUpload.preservesMask(rgba)) {
                    return accepted(texture, id, w, h, blur, clamp, "BC7", GL_COMPRESSED_RGBA_BPTC_UNORM, bytes);
                }
                if (TaczBcn.LOG_TEXTURES.get()) LOGGER.info("TaCZ BCn protecting alpha mask for {}", id);
            } catch (RuntimeException | LinkageError failure) {
                if (!loggedBc7Failure) {
                    loggedBc7Failure = true;
                    LOGGER.warn("BC7 rejected by the driver, trying S3TC", failure);
                }
            }
        }
        if (!GL.getCapabilities().GL_EXT_texture_compression_s3tc) return false;
        try (var blocks = BcnEncoder.encode(rgba, w, h, hud)) {
            if (blocks.data().remaining() >= rgba.remaining()) return false;
            int size = BcnUpload.uploadBound(blocks, w, h, blur, clamp);
            int format = blocks.hasAlpha() ? GL_COMPRESSED_RGBA_S3TC_DXT5_EXT : GL_COMPRESSED_RGB_S3TC_DXT1_EXT;
            return accepted(texture, id, w, h, blur, clamp, blocks.hasAlpha() ? "BC3" : "BC1", format, size);
        }
    }

    private static boolean accepted(AbstractTexture texture, ResourceLocation id, int w, int h, boolean blur,
                                    boolean clamp, String name, int format, int bytes) {
        TextureStreaming.uploaded(texture, id, bytes);
        if (!loggedFirstUpload || TaczBcn.LOG_TEXTURES.get()) {
            LOGGER.info("TaCZ BCn uploaded {} ({}x{}, {}), RGBA8 {} bytes -> {} bytes", id, w, h, name, w * h * 4, bytes);
            loggedFirstUpload = true;
        }
        return true;
    }
}

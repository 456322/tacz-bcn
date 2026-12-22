package dev.taczbcn;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.taczbcn.TextureCopies.Blocks;
import dev.taczbcn.mixin.NativeImageAccessor;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

import static org.lwjgl.opengl.EXTTextureCompressionS3TC.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

/** Immutable request. No game texture objects, render calls or pointers borrowed from vanilla. */
record TexturePreparation(ResourceLocation id, ResourceManager resources, UploadPlan plan, boolean hud,
                          boolean compress, boolean bc7, boolean s3tc, boolean protectAlpha,
                          int percent, int facePixels) {
    record Decoded(NativeImage image, ByteBuffer rgba, boolean blur, boolean clamp) implements AutoCloseable {
        @Override public void close() { image.close(); }
    }

    Decoded decode() throws IOException {
        // A queued request must not keep a stream or Resource from a closed resource pack.
        var resource = resources.getResourceOrThrow(id);
        boolean blur = false, clamp = false;
        try {
            var meta = resource.metadata().getSection(TextureMetadataSection.SERIALIZER);
            if (meta.isPresent()) {
                blur = meta.get().isBlur();
                clamp = meta.get().isClamp();
            }
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().debug("No texture metadata for {}", id, e);
        }
        NativeImage image = NativeImage.read(resource.open());
        try {
            int w = plan.width(), h = plan.height();
            if (image.getWidth() != w || image.getHeight() != h || image.format() != NativeImage.Format.RGBA) {
                throw new IOException("Invalid or changed texture " + id);
            }
            long address = ((NativeImageAccessor) (Object) image).taczbcn$getPixels();
            if (address == 0) throw new IOException("Missing pixels for " + id);
            ByteBuffer rgba = MemoryUtil.memByteBuffer(address, plan.bytes());
            return new Decoded(image, rgba, blur, clamp);
        } catch (IOException | RuntimeException | Error failure) {
            image.close();
            throw failure;
        }
    }

    Blocks encode(Decoded decoded, OffscreenEncoder encoder, BooleanSupplier cancelled) {
        try (decoded) {
            int w = plan.width(), h = plan.height();
            boolean blur = decoded.blur(), clamp = decoded.clamp();
            ByteBuffer rgba = decoded.rgba();
            if (cancelled.getAsBoolean()) return null;
            if (compress && !MeshTextureIndex.pixelArt(id, w, h, percent, facePixels)) {
                if (cancelled.getAsBoolean()) return null;
                if (bc7 && encoder != null) {
                    try {
                        byte[] data = encoder.encode(rgba, w, h, protectAlpha, cancelled);
                        if (data != null && data.length < plan.bytes()) {
                            return new Blocks(w, h, GL_COMPRESSED_RGBA_BPTC_UNORM, blur, clamp, data);
                        }
                    } catch (RuntimeException | LinkageError e) {
                        LogUtils.getLogger().warn("Background BC7 unavailable for {}, trying S3TC", id, e);
                    }
                }
                if (cancelled.getAsBoolean()) return null;
                if (s3tc) {
                    try (var blocks = BcnEncoder.encode(rgba, w, h, hud)) {
                        if (blocks.data().remaining() < plan.bytes()) {
                            int fmt = blocks.hasAlpha() ? GL_COMPRESSED_RGBA_S3TC_DXT5_EXT : GL_COMPRESSED_RGB_S3TC_DXT1_EXT;
                            return new Blocks(w, h, fmt, blur, clamp, copy(blocks.data()));
                        }
                    }
                }
            }
            return new Blocks(w, h, 0, blur, clamp, copy(rgba));
        }
    }

    private static byte[] copy(ByteBuffer data) {
        byte[] bytes = new byte[data.remaining()];
        data.duplicate().get(bytes);
        return bytes;
    }

    // Sample the source without allocating a second full-size NativeImage.
    static Blocks preview(ByteBuffer pixels, int w, int h, boolean blur, boolean clamp) {
        int step = (Math.max(w, h) + 255) / 256;
        int pw = Math.max(1, w / step), ph = Math.max(1, h / step);
        ByteBuffer out = ByteBuffer.allocate(pw * ph * 4).order(pixels.order());
        for (int y = 0; y < ph; y++) {
            int row = Math.min(h - 1, y * step + step / 2) * w;
            for (int x = 0; x < pw; x++) {
                out.putInt(pixels.getInt((row + Math.min(w - 1, x * step + step / 2)) * 4));
            }
        }
        return new Blocks(pw, ph, 0, blur, clamp, out.array());
    }
}

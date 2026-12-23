package dev.taczbcn.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.AlphaMask;
import dev.taczbcn.AlphaMaskCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** AR retains its own degeneracy test, UV bounds, wrapping and sampling order. */
@Pseudo
@Mixin(targets = "com.github.argon4w.acceleratedrendering.core.utils.CullerUtils", remap = false)
abstract class AcceleratedCullerMixin {
    @Redirect(method = "shouldCull", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/NativeImage;getWidth()I", remap = true), require = 0)
    private static int taczbcn$width(NativeImage image) {
        AlphaMask mask = AlphaMaskCache.get(image);
        return mask == null ? image.getWidth() : mask.width();
    }

    @Redirect(method = "shouldCull", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/NativeImage;getHeight()I", remap = true), require = 0)
    private static int taczbcn$height(NativeImage image) {
        AlphaMask mask = AlphaMaskCache.get(image);
        return mask == null ? image.getHeight() : mask.height();
    }

    @Redirect(method = "shouldCull", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/NativeImage;getPixelRGBA(II)I", remap = true), require = 0)
    private static int taczbcn$pixel(NativeImage image, int x, int y) {
        AlphaMask mask = AlphaMaskCache.get(image);
        return mask == null ? image.getPixelRGBA(x, y) : mask.opaqueAt(x, y) ? 0xff000000 : 0;
    }
}

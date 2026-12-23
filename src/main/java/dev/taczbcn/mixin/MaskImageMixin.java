package dev.taczbcn.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.AlphaMask;
import dev.taczbcn.AlphaMaskCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** AR owns the lifetime of the compact image, including eviction by its own LRU. */
@Mixin(NativeImage.class)
abstract class MaskImageMixin implements AlphaMaskCache.Image {
    @Unique private AlphaMask taczbcn$mask;

    @Override public AlphaMask taczbcn$mask() { return taczbcn$mask; }
    @Override public void taczbcn$mask(AlphaMask mask) { taczbcn$mask = mask; }

    @Inject(method = "close", at = @At("HEAD"))
    private void taczbcn$forget(CallbackInfo ci) {
        taczbcn$mask = null;
    }
}

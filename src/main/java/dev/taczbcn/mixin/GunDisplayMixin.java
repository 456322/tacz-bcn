package dev.taczbcn.mixin;

import dev.taczbcn.ModelResidency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the timestamp with the display, so reloading resources drops the old generation. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.resource.GunDisplayInstance", remap = false)
abstract class GunDisplayMixin implements ModelResidency.Tracked {
    @Unique private volatile long taczbcn$lastUsed;

    @Override
    public long taczbcn$lastUsed() {
        return taczbcn$lastUsed;
    }

    // Inventory warmup protects equipped/backpack items. The private load methods also cover
    // default-pack preloading, which need not pass through a public getter at all.
    @Inject(method = {"warmUpModel", "warmUpLod", "warmUpRuntime", "loadModelIfNecessary",
            "loadLodIfNecessary", "loadAnimationAfterModelReady"}, at = @At("HEAD"), require = 0)
    private void taczbcn$warm(CallbackInfo ci) {
        taczbcn$lastUsed = System.nanoTime();
    }

    @Inject(method = {"getGunModel", "getLodModel", "getAnimationStateMachine", "getStateMachineParam",
            "getShellModel", "getShellTextureLocation", "getModelTexture",
            "getExternalGunModel", "getExternalLodModel", "getExternalShellRenderer"},
            at = @At("HEAD"), require = 0)
    private void taczbcn$access(CallbackInfoReturnable<Object> ci) {
        taczbcn$lastUsed = System.nanoTime();
    }
}

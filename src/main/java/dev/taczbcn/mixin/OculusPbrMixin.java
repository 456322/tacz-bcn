package dev.taczbcn.mixin;

import dev.taczbcn.PbrResidency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe actual sampler requests, including hits in Oculus' own lazy cache. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.texture.pbr.PBRTextureManager", remap = false)
abstract class OculusPbrMixin {
    @Inject(method = "getOrLoadHolder(I)Lnet/irisshaders/iris/texture/pbr/PBRTextureHolder;",
            at = @At("RETURN"), require = 0)
    private void taczbcn$used(int base, CallbackInfoReturnable<Object> cir) {
        PbrResidency.used(this, base, cir.getReturnValue());
    }

    @Inject(method = "onDeleteTexture(I)V", at = @At("HEAD"), require = 0)
    private void taczbcn$deleted(int id, CallbackInfo ci) {
        PbrResidency.forget(id);
    }

    @Inject(method = "clear()V", at = @At("HEAD"), require = 0)
    private void taczbcn$clear(CallbackInfo ci) {
        PbrResidency.clear();
    }
}

package dev.taczbcn.mixin;

import dev.taczbcn.PbrResidency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe sampler requests, including cache hits in Iris or Oculus. */
@Pseudo
@Mixin(targets = PbrResidency.MANAGER, remap = false)
abstract class PbrTextureMixin {
    @Inject(method = "getOrLoadHolder", at = @At("RETURN"), require = 0)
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

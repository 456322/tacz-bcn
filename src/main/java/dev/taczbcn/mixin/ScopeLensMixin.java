package dev.taczbcn.mixin;

import dev.taczbcn.ScopeResidency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TaCZ 1.1.8 has no experimental scope renderer. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeLensRenderer", remap = false)
abstract class ScopeLensMixin {
    @Inject(method = "prepareCapture", at = @At("RETURN"), require = 0)
    private static void taczbcn$capture(CallbackInfoReturnable<Object> cir) {
        ScopeResidency.capture(cir.getReturnValue());
    }

    @Inject(method = "close()V", at = @At("RETURN"), require = 0)
    private static void taczbcn$closed(CallbackInfo ci) {
        ScopeResidency.closed();
    }
}

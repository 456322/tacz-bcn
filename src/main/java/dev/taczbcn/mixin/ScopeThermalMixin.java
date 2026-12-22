package dev.taczbcn.mixin;

import dev.taczbcn.ScopeResidency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeThermalRenderer", remap = false)
abstract class ScopeThermalMixin {
    @Inject(method = "attachSceneDepth(III)V", at = @At("HEAD"), require = 0)
    private static void taczbcn$thermal(int type, int object, int level, CallbackInfo ci) {
        // The mask already exists here, even if the later framebuffer compatibility check fails.
        if (object != 0) ScopeResidency.thermalUsed();
    }
}

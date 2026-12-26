package dev.taczbcn.mixin;

import dev.taczbcn.FabricClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class FabricMinecraftMixin {
    // World render events skip menus, previews and some resource reload frames.
    @Inject(method = "runTick", at = @At("RETURN"))
    private void taczbcn$afterFrame(boolean tick, CallbackInfo ci) {
        FabricClient.afterFrame();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void taczbcn$shutdown(CallbackInfo ci) {
        FabricClient.shutdown();
    }
}

package dev.taczbcn.mixin;

import dev.taczbcn.TextureStreaming;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractTexture.class)
abstract class TextureAccessMixin {
    @Inject(method = "getId", at = @At("HEAD"))
    private void taczbcn$touch(CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof SimpleTexture texture) TextureStreaming.access(texture);
    }

    @Inject(method = "releaseId", at = @At("HEAD"))
    private void taczbcn$forget(CallbackInfo ci) {
        if ((Object) this instanceof SimpleTexture texture) {
            if (RenderSystem.isOnRenderThread()) TextureStreaming.forget(texture);
            else RenderSystem.recordRenderCall(() -> TextureStreaming.forget(texture));
        }
    }
}

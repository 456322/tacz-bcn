package dev.taczbcn.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.AsyncTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static org.lwjgl.opengl.GL11C.*;

/** Never let Accelerated Rendering build a permanent culling mask from a temporary preview. */
@Pseudo
@Mixin(targets = "com.github.argon4w.acceleratedrendering.core.utils.TextureUtils", remap = false)
abstract class AcceleratedTextureMixin {
    // At this point the real texture is bound but the downloaded image hasn't entered AR's cache.
    // A null mask is AR's normal "draw every face" path.
    @Inject(method = "downloadTexture", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryStack;stackPush()Lorg/lwjgl/system/MemoryStack;"),
            require = 0, cancellable = true)
    private static void taczbcn$skipPreview(CallbackInfoReturnable<NativeImage> cir) {
        if (AsyncTextures.pendingBytes(glGetInteger(GL_TEXTURE_BINDING_2D)) > 0) cir.setReturnValue(null);
    }
}

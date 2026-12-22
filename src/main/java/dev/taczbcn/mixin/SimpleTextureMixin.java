package dev.taczbcn.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.TextureCompression;
import dev.taczbcn.AsyncTextures;
import net.minecraft.server.packs.resources.ResourceManager;
import dev.taczbcn.PbrResidency;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleTexture.class)
abstract class SimpleTextureMixin extends AbstractTexture implements PbrResidency.TextureSource {
    @Shadow @Final protected ResourceLocation location;

    @Override
    public ResourceLocation taczbcn$location() {
        return location;
    }

    // Take ownership before vanilla decodes the PNG. Keep doLoad for small images and compatibility mode.
    @Inject(method = "load", at = @At("HEAD"), cancellable = true)
    private void taczbcn$load(ResourceManager resources, CallbackInfo ci) {
        if (AsyncTextures.request(this, location, resources)) ci.cancel();
    }

    @Inject(method = "doLoad", at = @At("HEAD"), cancellable = true)
    private void taczbcn$upload(NativeImage image, boolean blur, boolean clamp, CallbackInfo ci) {
        if (TextureCompression.tryUpload(this, location, image, blur, clamp)) {
            // The normal NativeImage.upload(..., autoClose=true) will not run.
            image.close();
            ci.cancel();
        }
    }
}

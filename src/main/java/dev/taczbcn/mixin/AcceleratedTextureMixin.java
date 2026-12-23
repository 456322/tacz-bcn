package dev.taczbcn.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.taczbcn.AlphaMaskCache;
import dev.taczbcn.AsyncTextures;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.RenderType;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.lwjgl.opengl.GL11C.*;

/** Keep Accelerated Rendering's TaCZ transparency cache compact and reject preview readbacks. */
@Pseudo
@Mixin(targets = "com.github.argon4w.acceleratedrendering.core.utils.TextureUtils", remap = false)
abstract class AcceleratedTextureMixin {
    private static final ThreadLocal<NativeImage> TACZBCN$COMPACT_IMAGE = new ThreadLocal<>();

    @Inject(method = "downloadTexture", at = @At("HEAD"), require = 0, remap = false)
    private static void taczbcn$clearPrevious(CallbackInfoReturnable<NativeImage> cir) {
        TACZBCN$COMPACT_IMAGE.remove();
    }

    @Redirect(method = "downloadTexture", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectLinkedOpenHashMap;getAndMoveToFirst(Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 0, remap = false)
    private static Object taczbcn$preparedMask(Object2ObjectLinkedOpenHashMap<ResourceLocation, NativeImage> cache,
                                               Object key, RenderType type, int level) {
        ResourceLocation id = (ResourceLocation) key;
        NativeImage image = cache.getAndMoveToFirst(id);
        if (image != null || level != 0) return image;
        return AlphaMaskCache.consume(id, cache);
    }

    @ModifyArg(index = 1, method = "downloadTexture", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectLinkedOpenHashMap;putAndMoveToFirst(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
            remap = false), require = 0, remap = false)
    private static Object taczbcn$compactTexture(Object key, Object value) {
        if (!(key instanceof ResourceLocation id) || !(value instanceof NativeImage image)
                || !AlphaMaskCache.isTarget(id)) return value;
        NativeImage compact = AlphaMaskCache.compact(image);
        TACZBCN$COMPACT_IMAGE.set(compact);
        return compact;
    }

    @Inject(method = "downloadTexture", at = @At("RETURN"), require = 0, cancellable = true, remap = false)
    private static void taczbcn$returnCompactTexture(CallbackInfoReturnable<NativeImage> cir) {
        NativeImage compact = TACZBCN$COMPACT_IMAGE.get();
        if (compact != null) cir.setReturnValue(compact);
        TACZBCN$COMPACT_IMAGE.remove();
    }

    @Inject(method = "reload", at = @At("HEAD"), require = 0, remap = false)
    private static void taczbcn$clearMasks(CallbackInfo ci) {
        AlphaMaskCache.clear();
        TACZBCN$COMPACT_IMAGE.remove();
    }

    // At this point the real texture is bound but the downloaded image hasn't entered AR's cache.
    // A null mask is AR's normal "draw every face" path.
    @Inject(method = "downloadTexture", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryStack;stackPush()Lorg/lwjgl/system/MemoryStack;"),
            require = 0, cancellable = true)
    private static void taczbcn$skipPreview(CallbackInfoReturnable<NativeImage> cir) {
        if (AsyncTextures.pendingBytes(glGetInteger(GL_TEXTURE_BINDING_2D)) > 0) {
            TACZBCN$COMPACT_IMAGE.remove();
            cir.setReturnValue(null);
        }
    }
}

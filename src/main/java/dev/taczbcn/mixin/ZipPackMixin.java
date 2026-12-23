package dev.taczbcn.mixin;

import dev.taczbcn.ZipPackCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/** Keep TaCZ in charge of discovery order, validation, overlays and resource pack creation. */
@Pseudo
@Mixin(targets = "com.tacz.guns.resource.GunPackLoader", remap = false)
abstract class ZipPackMixin {
    @Inject(method = "fromZipPath(Ljava/nio/file/Path;)Lcom/tacz/guns/resource/GunPackLoader$GunPack;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void taczbcn$lookup(Path path, CallbackInfoReturnable<Object> cir) {
        if (!ZipPackCache.enabled()) return;
        Object pack = ZipPackCache.lookup(path);
        if (pack != null) cir.setReturnValue(pack);
    }

    @Inject(method = "fromZipPath(Ljava/nio/file/Path;)Lcom/tacz/guns/resource/GunPackLoader$GunPack;",
            at = @At("RETURN"), require = 0)
    private static void taczbcn$remember(Path path, CallbackInfoReturnable<Object> cir) {
        ZipPackCache.remember(path, cir.getReturnValue());
    }
}

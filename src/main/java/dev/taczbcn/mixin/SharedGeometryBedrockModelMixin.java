package dev.taczbcn.mixin;

import dev.taczbcn.SharedGeometry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Interns duplicate cube references after a TaCZ model has built its per-bone tree. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.bedrock.BedrockModel", remap = false)
abstract class SharedGeometryBedrockModelMixin {
    @Inject(method = "<init>(Lcom/tacz/guns/client/resource/pojo/model/BedrockModelPOJO;Lcom/tacz/guns/client/resource/pojo/model/BedrockVersion;)V",
            at = @At("TAIL"), require = 0, remap = false)
    private void taczbcn$shareGeometry(@Coerce Object pojo, @Coerce Object version, CallbackInfo ci) {
        SharedGeometry.shareModel(this, pojo, version);
    }
}

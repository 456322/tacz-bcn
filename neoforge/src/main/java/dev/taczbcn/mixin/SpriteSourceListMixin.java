package dev.taczbcn.mixin;

import dev.taczbcn.BlockAtlasFilter;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(SpriteSourceList.class)
abstract class SpriteSourceListMixin {
    @Shadow @Final private List<SpriteSource> sources;

    @Inject(method = "load", at = @At("RETURN"), require = 0)
    private static void taczbcn$filter(ResourceManager resources, ResourceLocation atlas,
                                        CallbackInfoReturnable<SpriteSourceList> cir) {
        if (!atlas.getNamespace().equals("minecraft") || !atlas.getPath().equals("blocks")) return;
        SpriteSourceListMixin loader = (SpriteSourceListMixin) (Object) cir.getReturnValue();
        BlockAtlasFilter.install(resources, loader.sources);
    }
}

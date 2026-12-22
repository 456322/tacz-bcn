package dev.taczbcn.mixin;

import net.minecraft.client.renderer.texture.atlas.sources.DirectoryLister;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DirectoryLister.class)
public interface DirectoryListerAccessor {
    @Accessor("sourcePath")
    String taczbcn$sourcePath();

    @Accessor("idPrefix")
    String taczbcn$idPrefix();
}

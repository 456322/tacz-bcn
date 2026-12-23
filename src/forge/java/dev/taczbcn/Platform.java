package dev.taczbcn;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModList;

record Platform(ForgeConfigSpec spec) {
    static final String PBR_MANAGER = "net.irisshaders.iris.texture.pbr.PBRTextureManager";
    static final String TEXTURE_TRACKER = "net.irisshaders.iris.texture.TextureTracker";
    static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    boolean isLoaded() {
        return spec.isLoaded();
    }

    static boolean supportsCompactMasks() {
        return ModList.get().getModContainerById("acceleratedrendering")
                .map(mod -> "1.0.18-1.20.1-alpha".equals(mod.getModInfo().getVersion().toString())).orElse(false);
    }

    static boolean isLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }
}

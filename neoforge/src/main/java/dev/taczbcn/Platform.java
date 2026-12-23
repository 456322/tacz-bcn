package dev.taczbcn;

import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.fml.ModList;

record Platform(ModConfigSpec spec) {
    static final String PBR_MANAGER = "net.irisshaders.iris.pbr.texture.PBRTextureManager";
    static final String TEXTURE_TRACKER = "net.irisshaders.iris.pbr.TextureTracker";
    static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    boolean isLoaded() {
        return spec.isLoaded();
    }

    static boolean supportsCompactMasks() {
        return ModList.get().getModContainerById("acceleratedrendering")
                .map(mod -> "1.0.18-1.21.1-alpha".equals(mod.getModInfo().getVersion().toString())).orElse(false);
    }

    static boolean isLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }
}

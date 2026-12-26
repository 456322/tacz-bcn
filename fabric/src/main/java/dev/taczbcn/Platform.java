package dev.taczbcn;

import net.fabricmc.loader.api.FabricLoader;

/** Fabric implementation of the small configuration and platform hooks used by common code. */
final class Platform {
    static final String PBR_MANAGER = IrisNames.PBR_MANAGER;
    static final String TEXTURE_TRACKER = IrisNames.TEXTURE_TRACKER;
    static final FabricConfig.Builder BUILDER = new FabricConfig.Builder();

    private final FabricConfig.Spec spec;
    private volatile FabricConfig configuration;

    Platform(FabricConfig.Spec spec) {
        this.spec = spec;
    }

    boolean isLoaded() {
        return configuration != null && configuration.isLoaded();
    }

    static boolean supportsCompactMasks() {
        return false;
    }

    static boolean isLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    synchronized void reload() {
        if (configuration == null) {
            configuration = new FabricConfig(FabricLoader.getInstance().getConfigDir(), spec);
        }
        configuration.reload();
    }
}

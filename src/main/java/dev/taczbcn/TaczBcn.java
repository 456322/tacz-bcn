package dev.taczbcn;

import java.util.function.Supplier;

import static dev.taczbcn.Platform.BUILDER;

/** Shared options and defaults for both client loaders. */
public final class TaczBcn {
    private TaczBcn() {}

    static final Supplier<Boolean> ENABLED = BUILDER
            .comment("Enable TaCZ texture, model and memory optimizations. Reload resources (F3+T) after changes.")
            .define("enabled", true);
    static final Supplier<Boolean> ZIP_METADATA = BUILDER
            .comment("Reuse validated ZIP gun pack descriptors while file attributes are unchanged. Disable when editing archives with preserved timestamps.")
            .define("cacheZipMetadata", true);
    static final Supplier<Boolean> COMPRESS_HUD = BUILDER
            .comment("Compress eligible TaCZ gun HUDs (longest side at least 1024).")
            .define("compressHud", true);
    static final Supplier<Boolean> PREFER_BC7 = BUILDER
            .comment("Prefer driver-encoded BC7 on OpenGL 4.2 or ARB_texture_compression_bptc devices.")
            .define("preferBC7", true);
    static final Supplier<Integer> BUDGET = BUILDER
            .comment("GPU budget in MiB for TaCZ and charm textures and their Iris/Oculus material maps. Base textures up to 64x64 are excluded. 0 disables budget eviction.")
            .defineInRange("textureBudgetMiB", 512, 0, 65536);
    static final Supplier<Boolean> ASYNC = BUILDER
            .comment("Prepare large textures in the background and stage uploads over several frames. Disable for compatibility.")
            .define("asyncUploads", true);
    static final Supplier<Integer> UPLOAD_MIB = BUILDER
            .comment("Maximum MiB staged per frame for background uploads. Lower this if frame times fluctuate.")
            .defineInRange("uploadMiBPerFrame", 4, 1, 64);
    static final Supplier<Integer> UPLOAD_MICROS = BUILDER
            .comment("Soft upload time budget per frame, in microseconds. A running GL call cannot be interrupted.")
            .defineInRange("uploadBudgetMicros", 1500, 100, 20000);
    static final Supplier<Integer> HOST_MIB = BUILDER
            .comment("System memory for recently encoded BCn textures in MiB. 0 disables this cache.")
            .defineInRange("hostCacheMiB", 128, 0, 1024);
    static final Supplier<Integer> EVICTIONS = BUILDER
            .comment("Maximum number of standalone textures released in one frame, including idle releases.")
            .defineInRange("maxEvictionsPerFrame", 4, 1, 64);
    static final Supplier<Integer> PIXEL_PERCENT = BUILDER
            .comment("Keep the original colors when the share of small UV faces exceeds this percentage. 100 disables protection.")
            .defineInRange("pixelArtPercent", 80, 0, 100);
    static final Supplier<Integer> FACE_PIXELS = BUILDER
            .comment("A face is small when its UV area in the actual PNG is strictly below this many pixels.")
            .defineInRange("pixelArtFacePixels", 96, 1, 65536);
    static final Supplier<Boolean> TRIM_BLOCK_ATLAS = BUILDER
            .comment("Keep standalone TaCZ block UV textures out of the automatic blocks atlas. Restart to resize an existing atlas.")
            .define("trimBlockAtlas", true);
    static final Supplier<Integer> TEXTURE_IDLE = BUILDER
            .comment("Seconds before idle TaCZ textures, host copies and Iris/Oculus PBR maps expire. 0 disables expiration.")
            .defineInRange("textureIdleSeconds", 300, 0, 86400);
    private static final Supplier<Boolean> COMPACT_CUBES = BUILDER
            .comment("Skip missing and geometrically collapsed TaCZ cube faces when baking models. Reload resources after changes.")
            .define("compactCubeFaces", true);
    private static final Supplier<Boolean> SHARE_GEOMETRY = BUILDER
            .comment("Reuse identical baked geometry between gun skins. Bone poses and animation stay per display.")
            .define("shareGunGeometry", true);
    private static final Supplier<Boolean> ALPHA_MASKS = BUILDER
            .comment("Store one visibility bit per texel instead of RGBA in supported Accelerated Rendering culling paths.")
            .define("compactAlphaMasks", true);
    static final Supplier<Integer> MODEL_IDLE = BUILDER
            .comment("Seconds before an unused gun display releases its models and animation. Requires TaCZ lazy loading. 0 disables.")
            .defineInRange("modelIdleSeconds", 300, 0, 86400);
    static final Supplier<Integer> SCOPE_IDLE = BUILDER
            .comment("Seconds before unused TaCZ lens and thermal buffers are released. 0 disables cleanup.")
            .defineInRange("scopeIdleSeconds", 15, 0, 3600);
    static final Supplier<Integer> MIN_PIXELS = BUILDER
            .comment("Additional minimum pixel area for compression. Longest side must always be at least 1024.")
            .defineInRange("minPixels", TexturePolicy.DEFAULT_MIN_PIXELS, 16, Integer.MAX_VALUE);
    static final Supplier<Boolean> LOG_TEXTURES = BUILDER
            .comment("Log compression, streaming work, timing, recovery and eviction decisions.")
            .define("logTextures", false);
    static final Platform CONFIG = new Platform(BUILDER.build());

    public static boolean compactCubesEnabled() {
        return CONFIG.isLoaded() && ENABLED.get() && COMPACT_CUBES.get();
    }

    public static boolean shareGeometryEnabled() {
        return CONFIG.isLoaded() && ENABLED.get() && SHARE_GEOMETRY.get();
    }

    public static boolean alphaMasksEnabled() {
        return CONFIG.isLoaded() && ENABLED.get() && ALPHA_MASKS.get();
    }
}

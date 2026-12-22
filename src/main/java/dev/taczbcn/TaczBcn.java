package dev.taczbcn;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;

@Mod("taczbcn")
public final class TaczBcn {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("Enable TaCZ texture compression and idle GPU resource cleanup. Reload resources (F3+T) after changes.")
            .define("enabled", true);
    static final ForgeConfigSpec.BooleanValue COMPRESS_HUD = BUILDER
            .comment("Compress eligible TaCZ gun HUDs (longest side at least 1024).")
            .define("compressHud", true);
    static final ForgeConfigSpec.BooleanValue PREFER_BC7 = BUILDER
            .comment("Prefer driver-encoded BC7 on OpenGL 4.2 or ARB_texture_compression_bptc devices.")
            .define("preferBC7", true);
    static final ForgeConfigSpec.IntValue BUDGET = BUILDER
            .comment("GPU budget in MiB for TaCZ standalone textures and their Oculus material maps. 0 disables eviction.")
            .defineInRange("textureBudgetMiB", 512, 0, 65536);
    static final ForgeConfigSpec.BooleanValue ASYNC = BUILDER
            .comment("Prepare large textures in the background and stage uploads over several frames. Disable for compatibility.")
            .define("asyncUploads", true);
    static final ForgeConfigSpec.IntValue UPLOAD_MIB = BUILDER
            .comment("Maximum MiB staged per frame for background uploads. Lower this if frame times fluctuate.")
            .defineInRange("uploadMiBPerFrame", 4, 1, 64);
    static final ForgeConfigSpec.IntValue UPLOAD_MICROS = BUILDER
            .comment("Soft upload time budget per frame, in microseconds. A running GL call cannot be interrupted.")
            .defineInRange("uploadBudgetMicros", 1500, 100, 20000);
    static final ForgeConfigSpec.IntValue HOST_MIB = BUILDER
            .comment("System memory for recently encoded BCn textures in MiB. 0 disables this cache.")
            .defineInRange("hostCacheMiB", 128, 0, 1024);
    static final ForgeConfigSpec.IntValue EVICTIONS = BUILDER
            .comment("Maximum number of standalone textures released in one frame, including idle releases.")
            .defineInRange("maxEvictionsPerFrame", 4, 1, 64);
    static final ForgeConfigSpec.IntValue PIXEL_PERCENT = BUILDER
            .comment("Keep the original colors when the share of small UV faces exceeds this percentage. 100 disables protection.")
            .defineInRange("pixelArtPercent", 80, 0, 100);
    static final ForgeConfigSpec.IntValue FACE_PIXELS = BUILDER
            .comment("A face is small when its UV area in the actual PNG is strictly below this many pixels.")
            .defineInRange("pixelArtFacePixels", 96, 1, 65536);
    static final ForgeConfigSpec.BooleanValue TRIM_BLOCK_ATLAS = BUILDER
            .comment("Keep standalone TaCZ block UV textures out of the automatic blocks atlas. Restart to resize an existing atlas.")
            .define("trimBlockAtlas", true);
    static final ForgeConfigSpec.IntValue TEXTURE_IDLE = BUILDER
            .comment("Seconds before idle TaCZ textures, host copies and Oculus PBR maps expire. 0 disables expiration.")
            .defineInRange("textureIdleSeconds", 300, 0, 86400);
    static final ForgeConfigSpec.IntValue SCOPE_IDLE = BUILDER
            .comment("Seconds before unused TaCZ lens and thermal buffers are released. 0 disables cleanup.")
            .defineInRange("scopeIdleSeconds", 15, 0, 3600);
    static final ForgeConfigSpec.IntValue MIN_PIXELS = BUILDER
            .comment("Additional minimum pixel area for compression. Longest side must always be at least 1024.")
            .defineInRange("minPixels", TexturePolicy.DEFAULT_MIN_PIXELS, 16, Integer.MAX_VALUE);
    static final ForgeConfigSpec.BooleanValue LOG_TEXTURES = BUILDER
            .comment("Log compression, streaming work, timing, recovery and eviction decisions.")
            .define("logTextures", false);
    static final ForgeConfigSpec CONFIG = BUILDER.build();

    // The injected FMLJavaModLoadingContext constructor is unavailable on earlier Forge 47 builds.
    @SuppressWarnings("removal")
    public TaczBcn() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, CONFIG);
    }
}

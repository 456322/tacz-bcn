package dev.taczbcn;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

@Mod("taczbcn")
@Mod.EventBusSubscriber(modid = "taczbcn", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ForgeClient {
    private static volatile CommentedFileConfig file;

    // Keep compatibility with older 47.x builds without an injected loading context.
    @SuppressWarnings("removal")
    public ForgeClient() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, TaczBcn.CONFIG.spec());
    }

    @Mod.EventBusSubscriber(modid = "taczbcn", value = Dist.CLIENT)
    public static final class GameEvents {
        @SubscribeEvent
        public static void shutdown(GameShuttingDownEvent event) {
            AsyncTextures.shutdown();
        }

        @SubscribeEvent
        public static void afterFrame(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.END) IdleCleanup.afterFrame();
        }
    }

    @SubscribeEvent
    public static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == TaczBcn.CONFIG.spec()
                && event.getConfig().getConfigData() instanceof CommentedFileConfig config) {
            file = config;
        }
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        // Filesystem notifications can be missed. Finish reading before TextureManager's apply phase.
        event.registerReloadListener(ClientConfigReload.listener(ForgeClient::refresh));
    }

    private static void refresh() {
        CommentedFileConfig config = file;
        if (config != null) {
            try {
                config.load();
                TaczBcn.CONFIG.spec().setConfig(config);
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Cannot reload TaCZ BCn client config", e);
            }
        }
    }
}

package dev.taczbcn;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.util.concurrent.CompletableFuture;

@Mod.EventBusSubscriber(modid = "taczbcn", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientConfigReload {
    private static volatile CommentedFileConfig file;

    private ClientConfigReload() {}

    @SubscribeEvent
    public static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == TaczBcn.CONFIG
                && event.getConfig().getConfigData() instanceof CommentedFileConfig config) {
            file = config;
        }
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        // Filesystem notifications can be missed. Finish reading before TextureManager's apply phase.
        event.registerReloadListener((barrier, resources, prepareProfiler, applyProfiler, worker, main) -> {
            AsyncTextures.beginReload();
            return CompletableFuture.runAsync(() -> {
                    refresh();
                    PackTextures.reload(resources);
                }, worker).thenCompose(barrier::wait);
        });
    }

    private static void refresh() {
        CommentedFileConfig config = file;
        if (config != null) {
            try {
                config.load();
                TaczBcn.CONFIG.setConfig(config);
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Cannot reload TaCZ BCn client config", e);
            }
        }
    }
}

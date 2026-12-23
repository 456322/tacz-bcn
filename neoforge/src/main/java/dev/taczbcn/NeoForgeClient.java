package dev.taczbcn;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

@Mod(value = "taczbcn", dist = Dist.CLIENT)
public final class NeoForgeClient {
    public NeoForgeClient(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, TaczBcn.CONFIG.spec());
        // NeoForge watches and reloads the client config itself.
        modBus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener(ClientConfigReload.listener(() -> {})));
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post event) -> IdleCleanup.afterFrame());
        NeoForge.EVENT_BUS.addListener((GameShuttingDownEvent event) -> AsyncTextures.shutdown());
    }
}

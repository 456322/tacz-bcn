package dev.taczbcn;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.TimeUnit;

@Mod.EventBusSubscriber(modid = "taczbcn", value = Dist.CLIENT)
public final class IdleCleanup {
    private static long lastSweep;

    private IdleCleanup() {}

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        AsyncTextures.shutdown();
    }

    @SubscribeEvent
    public static void afterFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !RenderSystem.isOnRenderThread()) return;
        AsyncTextures.pump();
        long now = System.nanoTime();
        if (!TaczBcn.CONFIG.isLoaded() || !TaczBcn.ENABLED.get()) return;
        long timeout = TimeUnit.SECONDS.toNanos(TaczBcn.TEXTURE_IDLE.get());
        TextureStreaming.finishFrame(now, timeout);
        if (now - lastSweep < TimeUnit.MILLISECONDS.toNanos(250)) return;
        lastSweep = now;
        PbrResidency.sweep(now, timeout);
        ScopeResidency.sweep(now, TimeUnit.SECONDS.toNanos(TaczBcn.SCOPE_IDLE.get()));
    }
}

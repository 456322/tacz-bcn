package dev.taczbcn;

import com.mojang.blaze3d.systems.RenderSystem;

import java.util.concurrent.TimeUnit;

final class IdleCleanup {
    private static long lastSweep;

    private IdleCleanup() {}

    static void afterFrame() {
        if (!RenderSystem.isOnRenderThread()) return;
        AsyncTextures.pump();
        long now = System.nanoTime();
        if (!TaczBcn.CONFIG.isLoaded() || !TaczBcn.ENABLED.get()) return;
        long timeout = TimeUnit.SECONDS.toNanos(TaczBcn.TEXTURE_IDLE.get());
        TextureStreaming.finishFrame(now, timeout);
        ModelResidency.afterFrame(now, TimeUnit.SECONDS.toNanos(TaczBcn.MODEL_IDLE.get()));
        if (now - lastSweep < TimeUnit.MILLISECONDS.toNanos(250)) return;
        lastSweep = now;
        PbrResidency.sweep(now, timeout);
        ScopeResidency.sweep(now, TimeUnit.SECONDS.toNanos(TaczBcn.SCOPE_IDLE.get()));
    }
}

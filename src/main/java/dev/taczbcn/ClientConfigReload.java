package dev.taczbcn;

import net.minecraft.server.packs.resources.PreparableReloadListener;

import java.util.concurrent.CompletableFuture;

final class ClientConfigReload {
    private ClientConfigReload() {}

    static PreparableReloadListener listener(Runnable refresh) {
        return (barrier, resources, prepareProfiler, applyProfiler, worker, main) -> {
            AsyncTextures.beginReload();
            SharedGeometry.clear();
            return CompletableFuture.runAsync(() -> {
                refresh.run();
                PackTextures.reload(resources);
            }, worker).thenCompose(barrier::wait);
        };
    }
}

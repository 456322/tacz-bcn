package dev.taczbcn;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class FabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        TaczBcn.CONFIG.reload();
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new Reload());
    }

    private static final class Reload implements IdentifiableResourceReloadListener {
        private final PreparableReloadListener listener = ClientConfigReload.listener(TaczBcn.CONFIG::reload);

        @Override
        public ResourceLocation getFabricId() {
            return ResourceLocation.tryParse("taczbcn:textures");
        }

        @Override
        public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager resources,
                                              ProfilerFiller prepare, ProfilerFiller apply,
                                              Executor worker, Executor main) {
            return listener.reload(barrier, resources, prepare, apply, worker, main);
        }
    }

    public static void afterFrame() {
        IdleCleanup.afterFrame();
    }

    public static void shutdown() {
        AsyncTextures.shutdown();
    }
}

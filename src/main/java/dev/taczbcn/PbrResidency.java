package dev.taczbcn;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Method;

/** Iris and Oculus are optional. Resolve their public API on first use, never on a cache hit. */
public final class PbrResidency {
    public static final String MANAGER = Platform.PBR_MANAGER;

    public interface TextureSource {
        ResourceLocation taczbcn$location();
    }

    private static final MaterialCache CACHE = new MaterialCache();
    private static ShaderApi api;
    private static boolean unavailable;

    private PbrResidency() {}

    public static void used(Object manager, int id, Object holder) {
        if (unavailable || holder == null || id <= 0 || !RenderSystem.isOnRenderThread()) return;
        try {
            if (api == null || api.manager != manager) {
                CACHE.clear();
                api = new ShaderApi(manager);
            }
            TextureStreaming.materialUsed(id);
            CACHE.used(api, id, holder, System.nanoTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
        }
    }

    public static void forget(int id) {
        if (RenderSystem.isOnRenderThread()) {
            TextureStreaming.materialGone(id);
            CACHE.forget(id);
        }
    }

    public static void clear() {
        if (RenderSystem.isOnRenderThread()) {
            CACHE.clear();
            TextureStreaming.materialsCleared();
        }
    }

    static boolean releaseForBase(int id) {
        if (unavailable || api == null) return false;
        try {
            return CACHE.releaseForBase(api, id, api.active());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            disable(ex);
            return false;
        }
    }

    static void sweep(long now, long timeout) {
        if (unavailable || api == null || CACHE.isEmpty() || timeout <= 0) return;
        try {
            int released = CACHE.expire(api, now, timeout, api.active(), 16);
            if (released > 0 && TaczBcn.LOG_TEXTURES.get()) {
                LogUtils.getLogger().info("TaCZ BCn released {} idle PBR material sets", released);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
        }
    }

    private static void disable(Throwable e) {
        unavailable = true;
        CACHE.clear();
        api = null;
        LogUtils.getLogger().warn("TaCZ BCn PBR cleanup disabled for this Iris/Oculus version", e);
    }

    private static final class ShaderApi implements MaterialCache.Backend {
        private static final String IRIS = "net.irisshaders.iris.";
        final Object manager, tracker;
        final Method getTexture, getHolder, delete, normal, specular;
        final Method getManager, getPipeline, currentNormal, currentSpecular;

        ShaderApi(Object manager) throws ReflectiveOperationException {
            this.manager = manager;
            ClassLoader loader = manager.getClass().getClassLoader();
            Class<?> tracking = loader.loadClass(Platform.TEXTURE_TRACKER);
            tracker = tracking.getField("INSTANCE").get(null);
            getTexture = tracking.getMethod("getTexture", int.class);
            getHolder = manager.getClass().getMethod("getHolder", int.class);
            delete = manager.getClass().getMethod("onDeleteTexture", int.class);
            normal = getHolder.getReturnType().getMethod("normalTexture");
            specular = getHolder.getReturnType().getMethod("specularTexture");
            getManager = loader.loadClass(IRIS + "Iris").getMethod("getPipelineManager");
            getPipeline = getManager.getReturnType().getMethod("getPipelineNullable");
            currentNormal = getPipeline.getReturnType().getMethod("getCurrentNormalTexture");
            currentSpecular = getPipeline.getReturnType().getMethod("getCurrentSpecularTexture");
        }

        @Override
        public MaterialCache.Maps identify(int base, Object holder) throws ReflectiveOperationException {
            if (!(getTexture.invoke(tracker, base) instanceof TextureSource texture)) return null;
            ResourceLocation id = texture.taczbcn$location();
            if (!PackTextures.isCandidate(id) || !PackTextures.isGunPack(id)) return null;
            // The shared single-color fallback textures are never owned by a gun.
            int n = normal.invoke(holder) instanceof SimpleTexture t ? t.getId() : 0;
            int s = specular.invoke(holder) instanceof SimpleTexture t ? t.getId() : 0;
            // Even an unmanaged tiny base may own larger shader maps. Transfer ownership
            // first, then exclude the entire holder from BCn eviction in that case.
            if (n == 0 && s == 0 || !TextureStreaming.materialSize(base, n, s)) return null;
            return new MaterialCache.Maps(holder, n, s);
        }

        MaterialCache.InUse active() throws ReflectiveOperationException {
            Object pipeline = getPipeline.invoke(getManager.invoke(null));
            return new MaterialCache.InUse(RenderSystem.getShaderTexture(0),
                    pipeline == null ? 0 : (int) currentNormal.invoke(pipeline),
                    pipeline == null ? 0 : (int) currentSpecular.invoke(pipeline));
        }

        @Override
        public Object lookup(int base) throws ReflectiveOperationException {
            return getHolder.invoke(manager, base);
        }

        @Override
        public void release(int base) throws ReflectiveOperationException {
            // The shader mod removes only this holder, closes its real maps and preserves its fallback maps.
            // The next getOrLoadHolder(base) reloads the original PNGs, with all four channels.
            delete.invoke(manager, base);
        }
    }
}

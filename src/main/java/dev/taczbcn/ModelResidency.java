package dev.taczbcn;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Replace an idle entry with a fresh TaCZ lazy display, including fresh external-model tasks. */
public final class ModelResidency {
    public interface Tracked {
        long taczbcn$lastUsed();
    }

    private static final ModelIdleQueue<ResourceLocation> QUEUE = new ModelIdleQueue<>();
    private static Bridge bridge;
    private static long previousFrame;
    private static boolean unavailable;

    private ModelResidency() {}

    static void afterFrame(long now, long timeout) {
        long frameStart = previousFrame;
        previousFrame = now;
        if (unavailable || !QUEUE.due(now)) return;
        if (timeout <= 0 || Minecraft.getInstance().getOverlay() != null) {
            QUEUE.clear();
            return;
        }
        try {
            if (bridge == null) bridge = new Bridge();
            if (!bridge.lazy()) {
                QUEUE.clear();
                return;
            }
            // A slow frame (or suspending the client) is not an idle interval for a gun
            // touched in this frame. Give the next frame a chance to renew its lease.
            long minimumAge = frameStart == 0 ? timeout : Math.max(timeout, now - frameStart + 1);
            int released = QUEUE.sweep(bridge.index, bridge, now, minimumAge, 4);
            if (released > 0 && TaczBcn.LOG_TEXTURES.get()) {
                LogUtils.getLogger().info("TaCZ BCn released {} idle gun displays", released);
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            unavailable = true;
            QUEUE.clear();
            LogUtils.getLogger().warn("Disabling idle gun model cleanup for this TaCZ version", e);
        }
    }

    // Only the expiry path reflects into TaCZ. No dependency on loader-specific mod jars
    // and no field writes to TaCZ's live state, locks, worker tasks or resource managers.
    private static final class Bridge implements ModelIdleQueue.Access<ResourceLocation> {
        private static final String CLIENT = "com.tacz.guns.client.resource.";
        final Class<?> type = Class.forName(CLIENT + "GunDisplayInstance");
        final Field config = Class.forName("com.tacz.guns.config.client.ResourceConfig")
                .getField("ENABLE_LAZY_CLIENT_ASSET_LOAD");
        final Field source = field(type, "display");
        final Method create = type.getMethod("create", ResourceLocation.class, source.getType());
        final Field main = field(type, "modelLoaded"), lod = field(type, "lodLoaded");
        final Field[] tasks = {field(type, "modelWarmUpTask"), field(type, "lodWarmUpTask"),
                field(type, "animationWarmUpTask")};
        final Field[] failed = {field(type, "modelLoadFailed"), field(type, "lodLoadFailed"),
                field(type, "animationLoadFailed")};
        final Map<ResourceLocation, Object> index;
        final Method refreshVariants;
        final Field[] external;
        final Field future;

        @SuppressWarnings("unchecked")
        Bridge() throws ReflectiveOperationException {
            // GunsmithLib stores references to the master display on the variant instances.
            // Resolve its public rebind hook BEFORE allowing any identity changes.
            refreshVariants = Platform.isLoaded("gunsmithlib")
                    ? Class.forName("mod.chloeprime.gunsmithlib.client.GunsmithLibClient")
                            .getMethod("applyDisplayRedirectionData")
                    : null;
            index = (Map<ResourceLocation, Object>) Class.forName(CLIENT + "ClientIndexManager")
                    .getField("GUN_DISPLAY").get(null);
            try {
                type.getMethod("getExternalModels");
            } catch (NoSuchMethodException legacy) {
                // TaCZ 1.1.8 predates the separate SBM path.
                external = new Field[0];
                future = null;
                return;
            }
            external = new Field[]{field(type, "externalGunModel"), field(type, "externalLodModel")};
            future = field(external[0].getType(), "task");
        }

        boolean lazy() throws IllegalAccessException {
            return config.get(null) instanceof Supplier<?> v && Boolean.TRUE.equals(v.get());
        }

        private static Field field(Class<?> type, String name) throws NoSuchFieldException {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }

        @Override
        public long lastUsed(Object display) {
            return display instanceof Tracked t && display.getClass() == type ? t.taczbcn$lastUsed() : 0;
        }

        @Override
        public boolean ready(Object display) throws IllegalAccessException {
            if (!main.getBoolean(display) && !lod.getBoolean(display)) return false;
            for (Field f : failed) if (f.getBoolean(display)) return false;
            for (Field task : tasks) if (pending(task.get(display))) return false;
            for (Field task : external) if (pending(future.get(task.get(display)))) return false;
            return true;
        }

        private static boolean pending(Object value) {
            return value != null && (!(value instanceof CompletableFuture<?> f)
                    || !f.isDone() || f.isCompletedExceptionally());
        }

        @Override
        public Object cold(ResourceLocation id, Object display) throws ReflectiveOperationException {
            return create.invoke(null, id, source.get(display));
        }

        @Override
        public void afterReplacementBatch() throws ReflectiveOperationException {
            if (refreshVariants != null) refreshVariants.invoke(null);
        }
    }
}

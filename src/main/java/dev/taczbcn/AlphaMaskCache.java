package dev.taczbcn;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.ResourceLocation;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Masks follow the small sentinel images held by Accelerated Rendering's image cache. */
public final class AlphaMaskCache {
    public interface Image {
        AlphaMask taczbcn$mask();
        void taczbcn$mask(AlphaMask mask);
    }

    private static final Set<NativeImage> MASKS = Collections.newSetFromMap(new WeakHashMap<>());

    // One-shot handoff only. AR keeps its own LRU, and a texture that is never culled
    // must not leave an unbounded duplicate in system memory.
    private static final LinkedHashMap<ResourceLocation, AlphaMask> PREPARED = new LinkedHashMap<>();
    private static final int LIMIT = 12 << 20;
    private static int preparedBytes;
    private static Method cachedImageSize;
    private static Method collectorType;
    private static boolean unsupported;
    private static final class Support {
        static final boolean VERIFIED = Platform.supportsCompactMasks();
    }

    private AlphaMaskCache() {}

    static boolean shouldPrepare() {
        if (!isEnabled() || unsupported) return false;
        try {
            if (collectorType == null) {
                Class<?> features = Class.forName("com.github.argon4w.acceleratedrendering.core.CoreFeature");
                collectorType = features.getMethod("getMeshCollectorType");
                cachedImageSize = features.getMethod("getCachedImageSize");
            }
            return collectorType.invoke(null) instanceof Enum<?> type && "CULLED".equals(type.name());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unsupported = true;
            return false;
        }
    }

    static synchronized void discard(ResourceLocation id) {
        AlphaMask old = PREPARED.remove(id);
        if (old != null) preparedBytes -= old.storedBytes();
    }

    static synchronized void prepare(ResourceLocation id, AlphaMask mask) {
        discard(id);
        if (mask.storedBytes() > LIMIT) return;
        while (PREPARED.size() >= 32 || preparedBytes + mask.storedBytes() > LIMIT) {
            discard(PREPARED.keySet().iterator().next());
        }
        PREPARED.put(id, mask);
        preparedBytes += mask.storedBytes();
    }

    static synchronized void clearPrepared() {
        PREPARED.clear();
        preparedBytes = 0;
    }

    /** Only called on a level-zero miss. Preserve the external mod's cache limit and ownership. */
    public static synchronized NativeImage consume(ResourceLocation id,
            Object2ObjectLinkedOpenHashMap<ResourceLocation, NativeImage> cache) {
        AlphaMask mask = PREPARED.get(id);
        if (mask == null || unsupported || !isEnabled()) return null;
        discard(id);
        int limit;
        try {
            limit = (int) cachedImageSize.invoke(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unsupported = true;
            return null;
        }
        if (limit < 1) return null;
        NativeImage image = sentinel(mask);
        cache.putAndMoveToFirst(id, image);
        if (cache.size() > limit) cache.removeLast().close();
        return image;
    }

    public static boolean isEnabled() {
        return TaczBcn.alphaMasksEnabled() && Support.VERIFIED;
    }

    public static boolean isTarget(ResourceLocation id) {
        return isEnabled() && PackTextures.isCandidate(id) && PackTextures.isGunPack(id);
    }

    public static NativeImage compact(NativeImage source) {
        NativeImage result = sentinel(AlphaMask.fromImage(source));
        source.close();
        return result;
    }

    private static NativeImage sentinel(AlphaMask mask) {
        NativeImage sentinel = new NativeImage(1, 1, false);
        boolean success = false;
        try {
            sentinel.setPixelRGBA(0, 0, 0xff000000);
            ((Image) (Object) sentinel).taczbcn$mask(mask);
            synchronized (MASKS) { MASKS.add(sentinel); }
            success = true;
            return sentinel;
        } finally {
            if (!success) {
                sentinel.close();
            }
        }
    }

    public static AlphaMask get(NativeImage image) {
        return ((Image) (Object) image).taczbcn$mask();
    }

    static long bytes() {
        long bytes = 0;
        synchronized (MASKS) {
            for (NativeImage image : MASKS) {
                AlphaMask mask = get(image);
                if (mask != null) bytes += mask.storedBytes();
            }
        }
        return bytes;
    }

    public static void clear() {
        clearPrepared();
        synchronized (MASKS) {
            for (NativeImage image : MASKS) image.close();
            MASKS.clear();
        }
    }
}

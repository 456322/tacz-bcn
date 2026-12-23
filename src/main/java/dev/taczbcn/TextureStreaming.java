package dev.taczbcn;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.lwjgl.opengl.GL11C.*;

/** Render thread only. Keep the vanilla texture object alive while its GL allocation is absent. */
public final class TextureStreaming {
    private static final Logger LOG = LogUtils.getLogger();
    private static final TextureBudget<Entry> BUDGET = new TextureBudget<>();
    private static final Map<AbstractTexture, Entry> LIVE = new IdentityHashMap<>();
    private static final Int2ObjectOpenHashMap<Entry> BY_ID = new Int2ObjectOpenHashMap<>();
    private static final Set<AbstractTexture> COLD = Collections.newSetFromMap(new WeakHashMap<>());
    private static final TextureCopies<AbstractTexture> COPIES = new TextureCopies<>();
    private static long frame, lastSweep;

    private TextureStreaming() {}

    private static final class Entry {
        final AbstractTexture texture;
        final ResourceLocation location;
        final int id;
        long bytes, maps, lastFrame, lastUse;

        Entry(AbstractTexture texture, ResourceLocation location, long bytes) {
            this.texture = texture;
            this.location = location;
            this.id = texture.getId();
            this.bytes = bytes;
            this.lastFrame = frame;
            this.lastUse = System.nanoTime();
        }
    }

    private static long hostLimit() {
        return (long) TaczBcn.HOST_MIB.get() << 20;
    }

    public static void forget(AbstractTexture texture) {
        if (!RenderSystem.isOnRenderThread()) return;
        AsyncTextures.cancel(texture);
        untrack(texture);
        COLD.remove(texture);
        COPIES.take(texture);
    }

    private static void untrack(AbstractTexture texture) {
        Entry old = LIVE.remove(texture);
        if (old != null) {
            BY_ID.remove(old.id, old);
            AlphaMaskCache.discard(old.location);
            BUDGET.remove(old);
        }
    }

    static void uploaded(AbstractTexture texture, ResourceLocation id, long bytes) {
        if (texture.getClass() != SimpleTexture.class) return;
        Entry e = LIVE.get(texture);
        if (e == null) {
            e = new Entry(texture, id, bytes);
            LIVE.put(texture, e);
            BY_ID.put(e.id, e);
        }
        updateSize(texture, bytes);
    }

    static void updateSize(AbstractTexture texture, long bytes) {
        Entry e = LIVE.get(texture);
        if (e == null) return;
        // A preview and its final image share an ID. Keep the shader holder's material accounting.
        e.bytes = bytes;
        BUDGET.record(e, bytes + e.maps, e.lastFrame);
    }

    static void retain(AbstractTexture texture, TextureCopies.Blocks blocks) {
        COPIES.put(texture, blocks, 0, hostLimit());
    }

    private static void used(Entry e) {
        if (e == null || e.lastFrame == frame) return;
        e.lastFrame = frame;
        e.lastUse = System.nanoTime();
        BUDGET.touch(e, frame);
    }

    public static void access(AbstractTexture texture) {
        if (!RenderSystem.isOnRenderThread()) return;
        Entry e = LIVE.get(texture);
        if (e != null) {
            used(e);
        } else if (!COLD.isEmpty() && COLD.remove(texture)) {
            // Remove the marker before load() can recursively call getId().
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            TextureCopies.Blocks copy = COPIES.take(texture);
            try {
                if (copy != null && texture instanceof PbrResidency.TextureSource source
                        && AsyncTextures.restore(texture, source.taczbcn$location(), copy)) return;
                texture.load(Minecraft.getInstance().getResourceManager());
            } catch (IOException | RuntimeException failure) {
                COLD.add(texture);
                LOG.warn("Could not restore a TaCZ texture", failure);
            } finally {
                GlStateManager._bindTexture(previous);
            }
        }
    }

    static void materialUsed(int id) {
        used(BY_ID.get(id));
    }

    static boolean materialSize(int id, int normal, int specular) {
        Entry e = BY_ID.get(id);
        int[] maps = {normal, specular};
        // Iris/Oculus now owns both maps, including maps attached to a tiny base.
        for (int map : maps) {
            Entry standalone = BY_ID.get(map);
            if (standalone != null && standalone != e) untrack(standalone.texture);
        }
        if (e == null) return false;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            long bytes = 0;
            for (int map : maps) {
                if (map <= 0 || !glIsTexture(map)) continue;
                long planned = AsyncTextures.pendingBytes(map);
                if (planned > 0) {
                    bytes += planned;
                    continue;
                }
                GlStateManager._bindTexture(map);
                bytes += 4L * glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH)
                        * glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
            }
            e.maps = bytes;
            BUDGET.record(e, e.bytes + bytes, frame);
            return true;
        } finally {
            GlStateManager._bindTexture(previous);
        }
    }

    static void materialGone(int id) {
        Entry e = BY_ID.get(id);
        if (e != null && e.maps != 0) {
            e.maps = 0;
            BUDGET.record(e, e.bytes, e.lastFrame);
        }
    }

    static void materialsCleared() {
        for (Entry entry : LIVE.values()) materialGone(entry.id);
    }

    private static void evict(Entry e, boolean expired) {
        long total = e.bytes + e.maps;
        if (e.maps != 0 && !PbrResidency.releaseForBase(e.id)) {
            BUDGET.record(e, total, frame);
            return;
        }
        var copy = expired ? null : COPIES.take(e.texture);
        // The release hook removes the live record. The shader mod owns and closes the attached PBR pair.
        e.texture.releaseId();
        COLD.add(e.texture);
        if (copy != null) COPIES.put(e.texture, copy, e.lastUse, hostLimit());
        if (TaczBcn.LOG_TEXTURES.get()) {
            LOG.info("TaCZ BCn evicted {} ({} bytes, {}), remaining {} bytes",
                    e.location, total, expired ? "idle" : "budget", BUDGET.bytes());
        }
    }

    static void finishFrame(long now, long timeout) {
        frame++;
        long limit = (long) TaczBcn.BUDGET.get() << 20;
        boolean sweep = lastSweep == 0 || now - lastSweep >= TimeUnit.SECONDS.toNanos(1);
        if (!sweep && (limit == 0 || BUDGET.bytes() <= limit)) return;
        for (int unit = 0; unit < 12; unit++) used(BY_ID.get(RenderSystem.getShaderTexture(unit)));
        int remaining = TaczBcn.EVICTIONS.get();
        if (sweep) {
            lastSweep = now;
            COPIES.trim(hostLimit(), now, timeout);
            if (timeout > 0) for (Entry e : List.copyOf(LIVE.values())) {
                if (now - e.lastUse < timeout || frame - e.lastFrame <= 2) continue;
                evict(e, true);
                if (--remaining == 0) {
                    lastSweep = 0; // Drain an idle backlog on the next frame.
                    break;
                }
            }
        }
        for (var e : BUDGET.trim(limit, frame, remaining)) evict(e, false);
    }
}

package dev.taczbcn;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_PACK_BUFFER_BINDING;

/** Render thread only. Keep the vanilla texture object alive while its GL allocation is absent. */
public final class TextureStreaming {
    private static final Logger LOG = LogUtils.getLogger();
    private static final TextureBudget<Entry> BUDGET = new TextureBudget<>();
    private static final Map<AbstractTexture, Entry> LIVE = new IdentityHashMap<>();
    private static final Int2ObjectOpenHashMap<Entry> BY_ID = new Int2ObjectOpenHashMap<>();
    private static final Set<AbstractTexture> COLD = Collections.newSetFromMap(new WeakHashMap<>());
    private static final LinkedHashMap<AbstractTexture, Copy> COPIES = new LinkedHashMap<>();
    private static final long MAX_HOST_BYTES = 128L << 20;
    private static long frame, hostBytes, lastSweep;

    private TextureStreaming() {}

    private static final class Entry {
        final AbstractTexture texture;
        final ResourceLocation location;
        final int id, width, height, format;
        final long bytes;
        final boolean blur, clamp;
        long maps, lastFrame, lastUse;

        Entry(AbstractTexture texture, ResourceLocation location, int width, int height, int format, long bytes,
              boolean blur, boolean clamp) {
            this.texture = texture;
            this.location = location;
            this.id = texture.getId();
            this.width = width;
            this.height = height;
            this.format = format;
            this.bytes = bytes;
            this.blur = blur;
            this.clamp = clamp;
            this.lastFrame = frame;
            this.lastUse = System.nanoTime();
        }
    }

    private record Copy(ResourceLocation id, int width, int height, int format, boolean blur, boolean clamp,
                        byte[] blocks, long lastUse) {}

    public static void forget(AbstractTexture texture) {
        if (!RenderSystem.isOnRenderThread()) return;
        Entry old = LIVE.remove(texture);
        if (old != null) {
            BY_ID.remove(old.id, old);
            BUDGET.remove(old);
        }
        COLD.remove(texture);
        takeCopy(texture);
    }

    static void uploaded(AbstractTexture texture, ResourceLocation id, int width, int height, int format,
                         long bytes, boolean blur, boolean clamp) {
        if (texture.getClass() != SimpleTexture.class) return;
        var e = new Entry(texture, id, width, height, format, bytes, blur, clamp);
        LIVE.put(texture, e);
        BY_ID.put(e.id, e);
        BUDGET.record(e, bytes, frame);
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
            Copy copy = takeCopy(texture);
            try {
                if (copy != null && TaczBcn.CONFIG.isLoaded() && TaczBcn.ENABLED.get()) {
                    ByteBuffer blocks = MemoryUtil.memAlloc(copy.blocks.length);
                    try {
                        GlStateManager._bindTexture(texture.getId());
                        BcnUpload.restore(blocks.put(copy.blocks).flip(), copy.format, copy.width, copy.height,
                                copy.blur, copy.clamp);
                        uploaded(texture, copy.id, copy.width, copy.height, copy.format, copy.blocks.length,
                                copy.blur, copy.clamp);
                        if (TaczBcn.LOG_TEXTURES.get()) LOG.info("TaCZ BCn restored {} from RAM", copy.id);
                        return;
                    } catch (RuntimeException failed) {
                        LOG.debug("Reloading {} from resource pack", copy.id, failed);
                    } finally {
                        MemoryUtil.memFree(blocks);
                    }
                }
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

    static void materialSize(int id, int normal, int specular) {
        Entry e = BY_ID.get(id);
        if (e == null) return;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            long bytes = 0;
            for (int map : new int[]{normal, specular}) {
                if (map <= 0 || !glIsTexture(map)) continue;
                GlStateManager._bindTexture(map);
                bytes += 4L * glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH)
                        * glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
            }
            e.maps = bytes;
            BUDGET.record(e, e.bytes + bytes, frame);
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

    private static Copy takeCopy(AbstractTexture texture) {
        Copy copy = COPIES.remove(texture);
        if (copy != null) hostBytes -= copy.blocks.length;
        return copy;
    }

    private static Copy snapshot(Entry e) {
        if (e.format == 0 || e.bytes > MAX_HOST_BYTES || glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING) != 0) return null;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        ByteBuffer blocks = MemoryUtil.memAlloc((int) e.bytes);
        try {
            GlStateManager._bindTexture(e.id);
            if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED) == GL_FALSE
                    || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_COMPRESSED_IMAGE_SIZE) != e.bytes) return null;
            glGetCompressedTexImage(GL_TEXTURE_2D, 0, blocks);
            if (glGetError() != GL_NO_ERROR) return null;
            byte[] data = new byte[(int) e.bytes];
            blocks.get(data);
            return new Copy(e.location, e.width, e.height, e.format, e.blur, e.clamp, data, e.lastUse);
        } finally {
            GlStateManager._bindTexture(previous);
            MemoryUtil.memFree(blocks);
        }
    }

    private static void evict(Entry e, boolean expired) {
        long total = e.bytes + e.maps;
        if (e.maps != 0 && !PbrResidency.releaseForBase(e.id)) {
            BUDGET.record(e, total, frame);
            return;
        }
        Copy copy = expired ? null : snapshot(e);
        // The release hook removes the live record. Oculus owns and closes the attached PBR pair.
        e.texture.releaseId();
        COLD.add(e.texture);
        if (copy != null) {
            while (hostBytes + copy.blocks.length > MAX_HOST_BYTES) takeCopy(COPIES.keySet().iterator().next());
            COPIES.put(e.texture, copy);
            hostBytes += copy.blocks.length;
        }
        if (TaczBcn.LOG_TEXTURES.get()) {
            LOG.info("TaCZ BCn evicted {} ({} bytes, {}), remaining {} bytes",
                    e.location, total, expired ? "idle" : "budget", BUDGET.bytes());
        }
    }

    static void finishFrame(long now, long timeout) {
        frame++;
        long limit = (long) TaczBcn.BUDGET.get() << 20;
        boolean sweep = timeout > 0 && now - lastSweep >= TimeUnit.SECONDS.toNanos(1);
        if (!sweep && (limit == 0 || BUDGET.bytes() <= limit)) return;
        for (int unit = 0; unit < 12; unit++) used(BY_ID.get(RenderSystem.getShaderTexture(unit)));
        if (sweep) {
            lastSweep = now;
            for (var iter = COPIES.values().iterator(); iter.hasNext();) {
                Copy copy = iter.next();
                if (now - copy.lastUse >= timeout) {
                    iter.remove();
                    hostBytes -= copy.blocks.length;
                }
            }
            int count = 0;
            for (Entry e : List.copyOf(LIVE.values())) {
                if (now - e.lastUse < timeout || frame - e.lastFrame <= 2) continue;
                evict(e, true);
                if (++count == 16) break;
            }
        }
        for (var e : BUDGET.trim(limit, frame, 8)) evict(e, false);
    }
}

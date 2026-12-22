package dev.taczbcn;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL30C.*;

/** Track per-slot use, not scope items. TaCZ recreates destroyed slots on the next prepareCapture. */
public final class ScopeResidency {
    private static final Map<Object, Slot> SLOTS = new IdentityHashMap<>();
    private static Method closeLens, closeThermal;
    private static List<?> pending;
    private static long lastThermal;
    private static boolean thermal, unavailable;

    private ScopeResidency() {}

    private static final class Slot {
        final TextureTarget target;
        long lastUse;

        Slot(Object capture) throws ReflectiveOperationException {
            Field field = capture.getClass().getDeclaredField("target");
            field.setAccessible(true);
            target = (TextureTarget) field.get(capture);
        }
    }

    public static void capture(Object capture) {
        if (unavailable || capture == null) return;
        try {
            Slot slot = SLOTS.get(capture);
            if (slot == null) {
                if (closeLens == null) {
                    Class<?> renderer = capture.getClass().getEnclosingClass();
                    Field lenses = renderer.getDeclaredField("LENSES");
                    lenses.setAccessible(true);
                    pending = (List<?>) lenses.get(null);
                    closeLens = renderer.getMethod("close");
                }
                slot = new Slot(capture);
                SLOTS.put(capture, slot);
            }
            slot.lastUse = System.nanoTime();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
        }
    }

    public static void thermalUsed() {
        if (unavailable) return;
        if (closeThermal == null) {
            try {
                closeThermal = Class.forName("com.tacz.guns.client.renderer.scope.ScopeThermalRenderer")
                        .getMethod("close");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                disable(e);
                return;
            }
        }
        thermal = true;
        lastThermal = System.nanoTime();
    }

    public static void closed() {
        if (!RenderSystem.isOnRenderThread()) return;
        SLOTS.clear();
        thermal = false;
    }

    static void sweep(long now, long timeout) {
        if (unavailable || timeout <= 0 || (SLOTS.isEmpty() && !thermal)
                || (pending != null && !pending.isEmpty())) return;
        boolean coolThermal = thermal && now - lastThermal >= timeout;
        int idle = 0;
        for (Slot slot : SLOTS.values()) if (now - slot.lastUse >= timeout) idle++;
        if (idle == 0 && !coolThermal) return;

        // RenderTarget.destroyBuffers unbinds both the current texture and framebuffer.
        int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            if (closeLens != null && idle == SLOTS.size() && (!thermal || coolThermal)) {
                closeLens.invoke(null); // Also releases the two shared contour targets.
                closed();
            } else {
                if (coolThermal) {
                    closeThermal.invoke(null);
                    thermal = false;
                }
                // A frame can contain several lenses. Retain active slots at their original indices.
                var iterator = SLOTS.values().iterator();
                while (iterator.hasNext()) {
                    Slot slot = iterator.next();
                    if (now - slot.lastUse < timeout) continue;
                    slot.target.destroyBuffers();
                    iterator.remove();
                }
            }
            if (TaczBcn.LOG_TEXTURES.get()) {
                LogUtils.getLogger().info("TaCZ BCn scope cleanup: idle slots={}, thermal={}", idle, coolThermal);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
        } finally {
            GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER, read == 0 || glIsFramebuffer(read) ? read : 0);
            GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw == 0 || glIsFramebuffer(draw) ? draw : 0);
            RenderSystem.activeTexture(unit);
            GlStateManager._bindTexture(texture == 0 || glIsTexture(texture) ? texture : 0);
        }
    }

    private static void disable(Throwable e) {
        unavailable = true;
        SLOTS.clear();
        LogUtils.getLogger().warn("TaCZ BCn scope cleanup disabled for this TaCZ version", e);
    }
}

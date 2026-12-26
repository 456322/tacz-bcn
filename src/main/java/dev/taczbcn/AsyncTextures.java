package dev.taczbcn;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import dev.taczbcn.TextureCopies.Blocks;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.*;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL42C.GL_COMPRESSED_RGBA_BPTC_UNORM;

/** Only the render thread owns game texture IDs, the upload buffer and the waiting list. */
public final class AsyncTextures {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<AbstractTexture, Job> CURRENT = new IdentityHashMap<>();
    private static final Int2ObjectOpenHashMap<Job> IDS = new Int2ObjectOpenHashMap<>();
    private static final ArrayDeque<Job> WAITING = new ArrayDeque<>();
    private static final ConcurrentLinkedDeque<Ready> READY = new ConcurrentLinkedDeque<>();
    private static final ExecutorService DECODER = worker("TaCZ PNG decoder");
    private static final ExecutorService WORKER = worker("TaCZ texture encoder");
    private static volatile long generation;
    private static int running;
    private static long reserved;
    private static Ready active;
    private static StagedUpload upload;
    private static OffscreenEncoder encoder;
    private static boolean initialized, stopping, fallback;

    private AsyncTextures() {}

    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
    }

    static void beginReload() {
        generation++;
        AlphaMaskCache.clearPrepared();
    }

    private static final class Job {
        final AbstractTexture texture;
        final ResourceLocation id;
        final int target;
        final boolean material;
        final TexturePreparation source;
        final Blocks cached;
        final boolean prepareMask;
        AlphaMask mask;
        final long start = System.nanoTime();
        final long revision = generation;
        volatile boolean cancelled;
        long uploadNanos, peakFrameNanos;
        int frames;

        Job(AbstractTexture texture, ResourceLocation id, boolean material, TexturePreparation source, Blocks cached) {
            this.texture = texture;
            this.id = id;
            this.target = texture.getId();
            this.material = material;
            this.source = source;
            this.cached = cached;
            prepareMask = source != null && source.protectAlpha() && !material && !source.hud()
                    && AlphaMaskCache.shouldPrepare() && PackTextures.isCandidate(id);
        }

        int reservation() {
            return cached == null ? source.plan().bytes() : cached.data().length;
        }

        boolean obsolete() { return cancelled || revision != generation; }
    }

    private record Ready(Job job, Blocks blocks, boolean preview, Throwable error) {}

    static boolean vanillaFallback() {
        return fallback;
    }

    private static boolean enabled() {
        return !stopping && !fallback && TaczBcn.CONFIG.isLoaded() && TaczBcn.ENABLED.get() && TaczBcn.ASYNC.get();
    }

    public static boolean request(AbstractTexture texture, ResourceLocation id, ResourceManager manager) {
        if (texture.getClass() != SimpleTexture.class || !RenderSystem.isOnRenderThread()) return false;
        // A fresh load (including F3+T) invalidates even a result already in the transfer queue.
        TextureStreaming.forget(texture);
        if (!enabled()) return false;
        String path = id.getPath();
        boolean hud = TexturePolicy.isHudTexture(path);
        boolean model = PackTextures.isCandidate(id);
        boolean material = path.endsWith("_n.png") || path.endsWith("_s.png");
        if (material) {
            var base = id.withPath(path.substring(0, path.length() - 6) + ".png");
            if (!PackTextures.isCandidate(base)) return false;
        } else if (!model && !hud && !TexturePolicy.streamOnly(path)) return false;
        var resource = manager.getResource(id).orElse(null);
        if (resource == null || !PackTextures.isGunPack(id, resource::sourcePackId)) return false;

        try {
            UploadPlan plan;
            try (var in = resource.open()) {
                plan = UploadPlan.read(in);
            }
            if (plan == null || !TexturePolicy.streamable(plan.width(), plan.height())) return false;
            boolean compress = !material && (model || hud && TaczBcn.COMPRESS_HUD.get())
                    && TexturePolicy.compressible(plan.width(), plan.height(), TaczBcn.MIN_PIXELS.get());
            var source = new TexturePreparation(id, manager, plan, hud, compress,
                    TaczBcn.PREFER_BC7.get() && BcnUpload.supportsBc7(),
                    GL.getCapabilities().GL_EXT_texture_compression_s3tc,
                    Platform.isLoaded("acceleratedrendering"), TaczBcn.PIXEL_PERCENT.get(), TaczBcn.FACE_PIXELS.get());
            return schedule(new Job(texture, id, material, source, null));
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.debug("Using vanilla loading for {}", id, failure);
            return false;
        }
    }

    static boolean restore(AbstractTexture texture, ResourceLocation id, Blocks blocks) {
        if (!enabled() || !TexturePolicy.streamable(blocks.width(), blocks.height())) return false;
        return schedule(new Job(texture, id, false, null, blocks));
    }

    private static boolean schedule(Job job) {
        // On reload, keep displaying the previous level until its replacement is ready.
        boolean existing = glIsTexture(job.target);
        if (!existing) {
            String path = job.id.getPath();
            byte[] pixel = path.endsWith("_n.png") ? new byte[]{-128,-128,-1,-1}
                    : job.material || TexturePolicy.isHudTexture(path) ? new byte[4] : new byte[]{96,96,96,-1};
            int bound = glGetInteger(GL_TEXTURE_BINDING_2D);
            try {
                glBindTexture(GL_TEXTURE_2D, job.target);
                try (var initial = new StagedUpload(pixel, 1, 1, 0, false, false)) {
                    initial.step(job.target, 4);
                }
            } finally {
                glBindTexture(GL_TEXTURE_2D, bound);
            }
        }
        CURRENT.put(job.texture, job);
        IDS.put(job.target, job);
        if (!job.material || MeshTextureIndex.isAddonTexture(job.id)) {
            TextureStreaming.uploaded(job.texture, job.id, existing ? job.reservation() : 4);
        }
        if (job.cached != null || !job.material) WAITING.addFirst(job);
        else WAITING.addLast(job);
        return true;
    }

    public static long pendingBytes(int id) {
        if (!RenderSystem.isOnRenderThread()) return 0;
        Job job = IDS.get(id);
        return job == null ? 0 : job.reservation();
    }

    static void cancel(AbstractTexture texture) {
        Job job = CURRENT.remove(texture);
        if (job == null) return;
        job.cancelled = true;
        IDS.remove(job.target, job);
        WAITING.remove(job);
        if (active != null && active.job == job) finishTransfer();
    }

    private static void dispatch() {
        // Queue lightweight resource handles only. Never retain an entire pack of decoded images.
        while (!WAITING.isEmpty() && running < 4) {
            Job job = WAITING.peekFirst();
            if (job.obsolete()) {
                cancel(job.texture);
                continue;
            }
            if (reserved + job.reservation() > UploadPlan.MAX_BYTES) break;
            WAITING.removeFirst();
            running++;
            reserved += job.reservation();
            if (job.cached != null) READY.add(new Ready(job, job.cached, false, null));
            else DECODER.execute(() -> prepare(job));
        }
    }

    private static void prepare(Job job) {
        TexturePreparation.Decoded decoded = null;
        try {
            if (job.obsolete()) {
                READY.add(new Ready(job, null, false, null));
                return;
            }
            decoded = job.source.decode();
            var pixels = decoded;
            if (!job.obsolete()) {
                var small = TexturePreparation.preview(pixels.rgba(), job.source.plan().width(),
                        job.source.plan().height(), pixels.blur(), pixels.clamp());
                READY.addFirst(new Ready(job, small, true, null));
            }
            // The decoder can show the next gun while the encoder is working on the last one.
            if (job.source.compress()) WORKER.execute(() -> encode(job, pixels));
            else encode(job, pixels);
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError failure) {
            if (decoded != null) decoded.close();
            READY.add(new Ready(job, null, false, failure));
        }
    }

    private static void encode(Job job, TexturePreparation.Decoded decoded) {
        try {
            if (job.prepareMask && !job.obsolete()) {
                // BC1 is opaque. BC3 preserves zero alpha and BC7 is checked against this
                // same predicate by the encoder. Publish only after final upload succeeds.
                try {
                    job.mask = AlphaMask.fromRgba(decoded.rgba(), job.source.plan().width(), job.source.plan().height());
                } catch (RuntimeException | OutOfMemoryError failure) {
                    LOG.debug("Falling back to AR image readback for {}", job.id, failure);
                }
            }
            Blocks result = job.source.encode(decoded, encoder, job::obsolete);
            READY.add(new Ready(job, result, false, null));
        } catch (RuntimeException | LinkageError | OutOfMemoryError failure) {
            READY.add(new Ready(job, null, false, failure));
        }
    }

    private static void finishTransfer() {
        if (upload != null) upload.close();
        if (!active.preview) {
            running--;
            reserved -= active.job.reservation();
        }
        active = null;
        upload = null;
    }

    private static void complete(Job job, Blocks image, boolean preview) {
        // A material may already have been transferred to its shader holder.
        TextureStreaming.updateSize(job.texture, image.data().length);
        if (preview) return;
        CURRENT.remove(job.texture);
        IDS.remove(job.target, job);
        if (job.mask != null) AlphaMaskCache.prepare(job.id, job.mask);
        if (image.format() != 0) TextureStreaming.retain(job.texture, image);
        if (TaczBcn.LOG_TEXTURES.get()) {
            String format = image.format() == 0 ? "RGBA8" : image.format() == GL_COMPRESSED_RGBA_BPTC_UNORM ? "BC7" : "S3TC";
            LOG.info("TaCZ BCn {} {} ({}x{}, {}) {} bytes, {} upload frames, {} us render work, {} us peak per job/frame, {} ms elapsed",
                    job.cached == null ? "streamed" : "restored", job.id, image.width(), image.height(), format,
                    image.data().length, job.frames, job.uploadNanos / 1000, job.peakFrameNanos / 1000, (System.nanoTime() - job.start) / 1000000);
        }
    }

    private static void recover(Job job, Throwable cause) {
        LOG.warn("TaCZ BCn background upload failed for {}, reloading the original image", job.id, cause);
        cancel(job.texture);
        fallback = true;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            job.texture.load(Minecraft.getInstance().getResourceManager());
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Could not load {}", job.id, failure);
        } finally {
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(previous);
            fallback = false;
        }
    }

    static void pump() {
        if (stopping) return;
        if (!initialized && enabled() && TaczBcn.PREFER_BC7.get() && BcnUpload.supportsBc7()) {
            initialized = true;
            encoder = OffscreenEncoder.create();
            if (encoder == null) LOG.warn("No separate BC7 context, using S3TC or RGBA for background uploads");
        }
        if (CURRENT.isEmpty() && running == 0) return;
        long start = System.nanoTime();
        dispatch();
        int allowance = TaczBcn.UPLOAD_MIB.get() << 20, micros = TaczBcn.UPLOAD_MICROS.get();
        Job last = null;
        long frameNanos = 0;
        while (allowance > 0 && System.nanoTime() - start < micros * 1000L) {
            if (active == null) active = READY.poll();
            if (active == null) return;
            Job job = active.job;
            if (job.cancelled || CURRENT.get(job.texture) != job) {
                finishTransfer();
                continue;
            }
            if (job.obsolete()) {
                cancel(job.texture);
                continue;
            }
            if (active.error != null) {
                recover(job, active.error);
                return;
            }
            Blocks image = active.blocks;
            try {
                if (upload == null) upload = new StagedUpload(image.data(), image.width(), image.height(),
                        image.format(), image.blur(), image.clamp());
                int before = upload.remaining();
                long now = System.nanoTime();
                int chunk = UploadPlan.nextChunk(before, allowance, now - start, micros);
                if (chunk == 0) break;
                if (job != last) {
                    job.frames++;
                    last = job;
                    frameNanos = 0;
                }
                boolean done = upload.step(job.target, chunk);
                allowance -= before - upload.remaining();
                long elapsed = System.nanoTime() - now;
                job.uploadNanos += elapsed;
                frameNanos += elapsed;
                job.peakFrameNanos = Math.max(job.peakFrameNanos, frameNanos);
                if (done) {
                    boolean preview = active.preview;
                    complete(job, image, preview);
                    finishTransfer();
                    // A final glTexImage call may serialize with the driver. Never stack two in one frame.
                    if (!preview) return;
                }
            } catch (RuntimeException | LinkageError failure) {
                recover(job, failure);
                return;
            }
        }
    }

    static void shutdown() {
        if (stopping || !RenderSystem.isOnRenderThread()) return;
        stopping = true;
        for (AbstractTexture texture : CURRENT.keySet().toArray(AbstractTexture[]::new)) cancel(texture);
        DECODER.shutdownNow();
        // Already queued encoder tasks own NativeImages. Let them observe cancellation and close them.
        WORKER.shutdown();
        try {
            DECODER.awaitTermination(2, TimeUnit.SECONDS);
            // GLFW must not destroy a context that is still current on another thread.
            if (WORKER.awaitTermination(10, TimeUnit.SECONDS) && encoder != null) encoder.close();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        READY.clear();
    }
}

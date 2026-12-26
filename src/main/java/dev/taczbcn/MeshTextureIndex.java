package dev.taczbcn;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Resolve standalone TaCZ, Mesh Loader, Charms and LR Tactical textures to their Bedrock models. */
final class MeshTextureIndex {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final FileToIdConverter TEXTURES = new FileToIdConverter("textures", ".png");
    private static final Set<String> FOLDERS = Set.of("guns", "attachments", "attachment_variants",
            "slot_adapters", "ammo", "blocks");
    private static final FileToIdConverter MODELS = FileToIdConverter.json("geo_models");
    private static final int PARALLEL_THRESHOLD = 128;
    private static final ThreadPoolExecutor INDEX_READERS = new ThreadPoolExecutor(
            2, 2, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
                Thread thread = new Thread(task, "TaCZ mesh index reader");
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
    static {
        INDEX_READERS.allowCoreThreadTimeOut(true);
    }
    private static final Object RELOAD_LOCK = new Object();
    private static long reloadGeneration;
    private record Key(ResourceLocation texture, int width, int height, int percent, int facePixels) {}
    private record ModelKey(ResourceLocation model, int width, int height, int facePixels) {}
    private record Index(Set<ResourceLocation> additional, Set<ResourceLocation> addonTextures,
                         Map<ResourceLocation, Set<ResourceLocation>> models, ResourceManager resources,
                         Map<Key, Boolean> results, Map<ModelKey, Optional<PixelArt.Counts>> geometry,
                         Map<ResourceLocation, Boolean> gunPacks) {}
    private static volatile Index current = new Index(Set.of(), Set.of(), Map.of(), null,
            new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>());

    private record ModelTexture(ResourceLocation model, ResourceLocation texture) {}

    private static final class Collected {
        final Set<ResourceLocation> textures = new HashSet<>();
        final Set<ResourceLocation> addonTextures = new HashSet<>();
        final Map<ResourceLocation, Set<ResourceLocation>> models = new HashMap<>();

        void merge(Collected other) {
            textures.addAll(other.textures);
            addonTextures.addAll(other.addonTextures);
            other.models.forEach((texture, ids) -> models.computeIfAbsent(texture, ignored -> new HashSet<>()).addAll(ids));
        }
    }

    private MeshTextureIndex() {}

    static boolean contains(ResourceLocation id) {
        return current.additional.contains(id);
    }

    /** True for an add-on's declared color texture and its paired normal/specular maps. */
    static boolean isAddonTexture(ResourceLocation file) {
        return current.addonTextures.contains(file);
    }

    /** Cache pack ownership once per resource generation for repeated texture upload checks. */
    static boolean isGunPackCached(ResourceLocation id, Supplier<String> source) {
        Index index = current;
        if ("tacz".equals(id.getNamespace()) || index.addonTextures.contains(id)) return true;
        return index.gunPacks.computeIfAbsent(id, unused -> PackTextures.SOURCE.equals(source.get()));
    }

    /** Source checks supplied by the active reload must always use that reload's resource directly. */
    static boolean isGunPack(ResourceLocation id, Supplier<String> source) {
        return "tacz".equals(id.getNamespace()) || isAddonTexture(id) || PackTextures.SOURCE.equals(source.get());
    }

    static boolean pixelArt(ResourceLocation id, int width, int height) {
        return pixelArt(id, width, height, TaczBcn.PIXEL_PERCENT.get(), TaczBcn.FACE_PIXELS.get());
    }

    static boolean pixelArt(ResourceLocation id, int width, int height, int percent, int facePixels) {
        if (percent == 100) return false;
        Index index = current;
        Set<ResourceLocation> models = index.models.get(id);
        if (models == null) return false;
        return index.results.computeIfAbsent(new Key(id, width, height, percent, facePixels), unused -> {
            for (var model : models) {
                var stats = index.geometry.computeIfAbsent(new ModelKey(model, width, height, facePixels), key -> {
                    var resource = index.resources.getResource(MODELS.idToFile(key.model()));
                    if (resource.isEmpty()) return Optional.empty();
                    try (Reader reader = resource.get().openAsReader()) {
                        return Optional.of(PixelArt.count(JsonParser.parseReader(reader).getAsJsonObject(),
                                key.width(), key.height(), key.facePixels()));
                    } catch (IOException | RuntimeException ex) {
                        LOGGER.debug("Ignoring unreadable UV data for {}", key.model(), ex);
                        return Optional.empty();
                    }
                }).orElse(null);
                if (stats == null) continue;
                if (TaczBcn.CONFIG.isLoaded() && TaczBcn.LOG_TEXTURES.get()) {
                    LOGGER.info("TaCZ BCn {} UV area below {} pixels: {}/{} faces, pixel art={}",
                            id, facePixels, stats.small(), stats.faces(), stats.protectedMap(percent));
                }
                if (stats.protectedMap(percent)) return true;
            }
            return false;
        });
    }

    // Publish the complete set before TextureManager re-uploads any previously loaded texture.
    static void reload(ResourceManager resources, boolean meshLoader, boolean tactical) {
        long generation;
        synchronized (RELOAD_LOCK) {
            generation = ++reloadGeneration;
        }

        Collected collected = scanEntries(new ArrayList<>(resources.listResources("display",
                id -> isDisplay(id.getPath()) || tactical && isTacticalDisplay(id)).entrySet()), (entry, result) -> {
            if (tactical && isTacticalDisplay(entry.getKey())) scanAddon(entry, result);
            else scanDisplay(entry, result);
        });
        if (!meshLoader) collected.textures.removeIf(id -> !collected.addonTextures.contains(id)
                && !id.getPath().startsWith("textures/block/uv/"));
        collected.merge(scanEntries(new ArrayList<>(resources.listResources("tacz_charms/charms",
                id -> isCharmDefinition(id.getPath())).entrySet()), MeshTextureIndex::scanAddon));
        if (publish(generation, collected, resources)) {
            LOGGER.debug("Indexed {} additional TaCZ model textures", collected.textures.size());
        }
    }

    private static void scanDisplay(Map.Entry<ResourceLocation, Resource> entry,
                                    Collected collected) {
        ResourceLocation id = entry.getKey();
        var resource = entry.getValue();
        // listResources already resolves each location to the highest-priority pack resource.
        if (!"tacz".equals(id.getNamespace()) && !PackTextures.SOURCE.equals(resource.sourcePackId())) return;
        try (Reader reader = resource.openAsReader()) {
            collectDisplay(reader, collected.textures, collected.models);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Skipping TaCZ mesh display {}", id, e);
        }
    }

    private static void scanAddon(Map.Entry<ResourceLocation, Resource> entry,
                                  Collected collected) {
        ResourceLocation id = entry.getKey();
        if ("minecraft".equals(id.getNamespace())) return;
        try (Reader reader = entry.getValue().openAsReader()) {
            collectAddon(reader, collected.textures, collected.models, collected.addonTextures);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Skipping add-on model definition {}", id, e);
        }
    }

    @FunctionalInterface
    private interface EntryScanner {
        void scan(Map.Entry<ResourceLocation, Resource> entry, Collected collected);
    }

    private static Collected scanEntries(List<Map.Entry<ResourceLocation, Resource>> entries,
                                         EntryScanner scanner) {
        if (entries.size() < PARALLEL_THRESHOLD) return scanRange(entries, scanner, 0, entries.size());
        int middle = entries.size() / 2;
        Future<Collected> first = INDEX_READERS.submit(() -> scanRange(entries, scanner, 0, middle));
        Future<Collected> second = INDEX_READERS.submit(() -> scanRange(entries, scanner, middle, entries.size()));
        try {
            Collected result = first.get();
            result.merge(second.get());
            return result;
        } catch (InterruptedException interrupted) {
            first.cancel(true);
            second.cancel(true);
            LOGGER.warn("TaCZ mesh indexing was interrupted; finishing on the reload worker");
            Collected result = scanRange(entries, scanner, 0, entries.size());
            Thread.currentThread().interrupt();
            return result;
        } catch (ExecutionException | RuntimeException failure) {
            first.cancel(true);
            second.cancel(true);
            LOGGER.warn("Parallel TaCZ mesh indexing failed; finishing on the reload worker", failure);
            return scanRange(entries, scanner, 0, entries.size());
        }
    }

    private static Collected scanRange(List<Map.Entry<ResourceLocation, Resource>> entries,
                                       EntryScanner scanner, int start, int end) {
        Collected collected = new Collected();
        for (int i = start; i < end; i++) scanner.scan(entries.get(i), collected);
        return collected;
    }

    private static boolean publish(long generation, Collected collected, ResourceManager resources) {
        Map<ResourceLocation, Set<ResourceLocation>> immutableModels = new HashMap<>();
        collected.models.forEach((texture, ids) -> immutableModels.put(texture, Set.copyOf(ids)));
        Index replacement = new Index(Set.copyOf(collected.textures), Set.copyOf(collected.addonTextures),
                Map.copyOf(immutableModels), resources, new ConcurrentHashMap<>(), new ConcurrentHashMap<>(),
                new ConcurrentHashMap<>());
        synchronized (RELOAD_LOCK) {
            if (generation != reloadGeneration) return false;
            current = replacement;
            return true;
        }
    }

    static boolean isCharmDefinition(String path) {
        return path.startsWith("tacz_charms/charms/") && path.endsWith(".json");
    }

    private static boolean isTacticalDisplay(ResourceLocation id) {
        String path = id.getPath();
        if (!path.endsWith(".json")) return false;
        // These three managers read every namespace. The shield and table use fixed IDs.
        return path.startsWith("display/melee/") || path.startsWith("display/consumable/")
                || path.startsWith("display/throwable/") || ("lrtactical".equals(id.getNamespace())
                && (path.equals("display/shield/flash_shield.json") || path.equals("display/blocks/smith_table.json")));
    }

    static boolean isDisplay(String path) {
        if (!path.startsWith("display/") || !path.endsWith(".json")) return false;
        int end = path.indexOf('/', "display/".length());
        return end > 0 && FOLDERS.contains(path.substring("display/".length(), end));
    }

    /** Read just the display fields used by the texture index. Unknown JSON subtrees are skipped. */
    static void collectDisplay(Reader source, Set<ResourceLocation> textures,
                               Map<ResourceLocation, Set<ResourceLocation>> models) throws IOException {
        JsonReader reader = new JsonReader(source);
        reader.setLenient(true);
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            requireEnd(reader);
            return;
        }

        ResourceLocation model = null, texture = null;
        ModelTexture lod = null, shell = null, entity = null;
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "model" -> model = readId(reader);
                case "texture" -> texture = readId(reader);
                case "lod" -> lod = readModelTexture(reader);
                case "shell" -> shell = readModelTexture(reader);
                case "entity" -> entity = readModelTexture(reader);
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        requireEnd(reader);

        addModel(new ModelTexture(model, texture), textures, models);
        addModel(lod, textures, models);
        addModel(shell, textures, models);
        addModel(entity, textures, models);
    }

    /** Read an add-on's model and texture while skipping metadata unrelated to the index. */
    static void collectAddon(Reader source, Set<ResourceLocation> textures,
                             Map<ResourceLocation, Set<ResourceLocation>> models,
                             Set<ResourceLocation> addonTextures) throws IOException {
        ModelTexture pair = readModelTextureDocument(source);
        addAddon(pair, textures, models, addonTextures);
    }

    private static ModelTexture readModelTextureDocument(Reader source) throws IOException {
        JsonReader reader = new JsonReader(source);
        reader.setLenient(true);
        ModelTexture result = readModelTexture(reader);
        requireEnd(reader);
        return result;
    }

    private static ModelTexture readModelTexture(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            return null;
        }
        ResourceLocation model = null, texture = null;
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "model" -> model = readId(reader);
                case "texture" -> texture = readId(reader);
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return new ModelTexture(model, texture);
    }

    private static ResourceLocation readId(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) {
            reader.skipValue();
            return null;
        }
        String name = reader.nextString();
        return name.isBlank() ? null : ResourceLocation.tryParse(name);
    }

    private static void requireEnd(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Unexpected data after JSON value");
    }

    private static void addAddon(ModelTexture pair, Set<ResourceLocation> textures,
                                 Map<ResourceLocation, Set<ResourceLocation>> models,
                                 Set<ResourceLocation> addonTextures) {
        if (pair == null) return;
        ResourceLocation model = pair.model();
        ResourceLocation texture = pair.texture();
        if (model == null || texture == null || "minecraft".equals(texture.getNamespace())) return;

        ResourceLocation file = TEXTURES.idToFile(texture);
        if (!TexturePolicy.isColorMap(file.getPath())) return;

        textures.add(file);
        models.computeIfAbsent(file, ignored -> new HashSet<>()).add(model);
        addonTextures.add(file);
        addonTextures.add(TEXTURES.idToFile(texture.withSuffix("_n")));
        addonTextures.add(TEXTURES.idToFile(texture.withSuffix("_s")));
    }

    private static void addModel(ModelTexture pair, Set<ResourceLocation> textures,
                                 Map<ResourceLocation, Set<ResourceLocation>> models) {
        if (pair == null) return;
        ResourceLocation modelId = pair.model();
        if (modelId == null) return;
        ResourceLocation texture = pair.texture();
        if (texture == null || "minecraft".equals(texture.getNamespace())) return;
        ResourceLocation file = TEXTURES.idToFile(texture);
        String path = file.getPath();
        if (TexturePolicy.isColorMap(path)) models.computeIfAbsent(file, ignored -> new HashSet<>()).add(modelId);
        if (TexturePolicy.isColorMap(path) && !TexturePolicy.isModelTexture(path)) textures.add(file);
    }

    static ResourceLocation id(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
        String name = value.getAsString();
        return name.isBlank() ? null : ResourceLocation.tryParse(name);
    }
}

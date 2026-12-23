package dev.taczbcn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Resolve standalone TaCZ, Mesh Loader and Charms textures to their Bedrock models. */
final class MeshTextureIndex {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final FileToIdConverter TEXTURES = new FileToIdConverter("textures", ".png");
    private static final Set<String> FOLDERS = Set.of("guns", "attachments", "attachment_variants",
            "slot_adapters", "ammo", "blocks");
    private static final FileToIdConverter MODELS = FileToIdConverter.json("geo_models");
    private record Key(ResourceLocation texture, int width, int height, int percent, int facePixels) {}
    private record Index(Set<ResourceLocation> additional, Set<ResourceLocation> charms,
                         Map<ResourceLocation, Set<ResourceLocation>> models, ResourceManager resources,
                         Map<Key, Boolean> results) {}
    private static volatile Index current = new Index(Set.of(), Set.of(), Map.of(), null, new ConcurrentHashMap<>());

    private MeshTextureIndex() {}

    static boolean contains(ResourceLocation id) {
        return current.additional.contains(id);
    }

    /** True for a charm's declared color texture and its paired normal/specular maps. */
    static boolean isCharm(ResourceLocation file) {
        return current.charms.contains(file);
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
                var resource = index.resources.getResource(MODELS.idToFile(model));
                if (resource.isEmpty()) continue;
                try (Reader reader = resource.get().openAsReader()) {
                    var stats = PixelArt.count(JsonParser.parseReader(reader).getAsJsonObject(), width, height, facePixels);
                    if (TaczBcn.CONFIG.isLoaded() && TaczBcn.LOG_TEXTURES.get()) {
                        LOGGER.info("TaCZ BCn {} UV area below {} pixels: {}/{} faces, pixel art={}",
                                id, facePixels, stats.small(), stats.faces(), stats.protectedMap(percent));
                    }
                    if (stats.protectedMap(percent)) return true;
                } catch (IOException | RuntimeException ex) {
                    LOGGER.debug("Ignoring unreadable UV data for {}", model, ex);
                }
            }
            return false;
        });
    }

    // Publish the complete set before TextureManager re-uploads any previously loaded texture.
    static void reload(ResourceManager resources, boolean meshLoader) {
        Set<ResourceLocation> textures = new HashSet<>();
        Set<ResourceLocation> charmTextures = new HashSet<>();
        Map<ResourceLocation, Set<ResourceLocation>> models = new HashMap<>();
        resources.listResources("display", id -> isDisplay(id.getPath())).forEach((id, resource) -> {
            if (!PackTextures.isGunPack(id, resource::sourcePackId)) return;
            try (Reader reader = resource.openAsReader()) {
                collect(JsonParser.parseReader(reader), textures, models);
            } catch (IOException | RuntimeException e) {
                LOGGER.debug("Skipping TaCZ mesh display {}", id, e);
            }
        });
        if (!meshLoader) textures.removeIf(id -> !id.getPath().startsWith("textures/block/uv/"));
        resources.listResources("tacz_charms/charms", id -> isCharmDefinition(id.getPath()))
                .forEach((id, resource) -> {
                    if ("minecraft".equals(id.getNamespace())) return;
                    try (Reader reader = resource.openAsReader()) {
                        collectCharm(JsonParser.parseReader(reader), textures, models, charmTextures);
                    } catch (IOException | RuntimeException e) {
                        LOGGER.debug("Skipping TaCZ charm definition {}", id, e);
                    }
                });
        publish(textures, charmTextures, models, resources);
        LOGGER.debug("Indexed {} additional TaCZ model textures", textures.size());
    }

    private static void publish(Set<ResourceLocation> textures, Set<ResourceLocation> charms,
                                Map<ResourceLocation, Set<ResourceLocation>> models, ResourceManager resources) {
        Map<ResourceLocation, Set<ResourceLocation>> immutableModels = new HashMap<>();
        models.forEach((texture, ids) -> immutableModels.put(texture, Set.copyOf(ids)));
        current = new Index(Set.copyOf(textures), Set.copyOf(charms), Map.copyOf(immutableModels), resources,
                new ConcurrentHashMap<>());
    }

    static boolean isCharmDefinition(String path) {
        return path.startsWith("tacz_charms/charms/") && path.endsWith(".json");
    }

    static boolean isDisplay(String path) {
        if (!path.startsWith("display/") || !path.endsWith(".json")) return false;
        int end = path.indexOf('/', "display/".length());
        return end > 0 && FOLDERS.contains(path.substring("display/".length(), end));
    }

    static void collect(JsonElement display, Set<ResourceLocation> textures) {
        collect(display, textures, new HashMap<>());
    }

    static void collect(JsonElement display, Set<ResourceLocation> textures,
                        Map<ResourceLocation, Set<ResourceLocation>> models) {
        if (!display.isJsonObject()) return;
        JsonObject root = display.getAsJsonObject();
        addModel(root, textures, models);
        addModel(root.get("lod"), textures, models);
        addModel(root.get("shell"), textures, models);
        addModel(root.get("entity"), textures, models);
    }

    static void collectCharm(JsonElement definition, Set<ResourceLocation> textures,
                             Map<ResourceLocation, Set<ResourceLocation>> models,
                             Set<ResourceLocation> charms) {
        if (!definition.isJsonObject()) return;
        JsonObject root = definition.getAsJsonObject();
        ResourceLocation model = id(root.get("model"));
        ResourceLocation texture = id(root.get("texture"));
        if (model == null || texture == null || "minecraft".equals(texture.getNamespace())) return;

        ResourceLocation file = TEXTURES.idToFile(texture);
        if (!TexturePolicy.isColorMap(file.getPath())) return;

        textures.add(file);
        models.computeIfAbsent(file, ignored -> new HashSet<>()).add(model);
        charms.add(file);
        charms.add(TEXTURES.idToFile(texture.withSuffix("_n")));
        charms.add(TEXTURES.idToFile(texture.withSuffix("_s")));
    }

    private static void addModel(JsonElement element, Set<ResourceLocation> textures,
                                 Map<ResourceLocation, Set<ResourceLocation>> models) {
        if (element == null || !element.isJsonObject()) return;
        JsonObject model = element.getAsJsonObject();
        ResourceLocation modelId = id(model.get("model"));
        if (modelId == null) return;
        ResourceLocation texture = id(model.get("texture"));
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

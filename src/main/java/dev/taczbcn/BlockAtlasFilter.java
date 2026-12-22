package dev.taczbcn;

import com.google.common.io.CharStreams;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import dev.taczbcn.mixin.DirectoryListerAccessor;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.renderer.texture.atlas.sources.DirectoryLister;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Prevent the vanilla directory scan from duplicating TaCZ's standalone block entity textures. */
public final class BlockAtlasFilter implements SpriteSource {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final SpriteSource directory;
    private final Set<ResourceLocation> standalone;

    private BlockAtlasFilter(SpriteSource directory, Set<ResourceLocation> standalone) {
        this.directory = directory;
        this.standalone = standalone;
    }

    public static void install(ResourceManager resources, List<SpriteSource> sources) {
        if (!TaczBcn.CONFIG.isLoaded() || !TaczBcn.ENABLED.get() || !TaczBcn.TRIM_BLOCK_ATLAS.get()) return;
        try {
            for (int i = 0; i < sources.size(); i++) {
                SpriteSource source = sources.get(i);
                if (!(source instanceof DirectoryLister) || !(source instanceof DirectoryListerAccessor info)
                        || !"block".equals(info.taczbcn$sourcePath()) || !"block/".equals(info.taczbcn$idPrefix())) continue;
                // Stitching and TaCZ display indexing run in parallel. Use the current reload's resources.
                Set<ResourceLocation> candidates = candidates(resources);
                if (!candidates.isEmpty()) sources.set(i, new BlockAtlasFilter(source, candidates));
                return; // Leave explicit atlas sources and additional directory requests intact.
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("TaCZ BCn could not check model references, keeping the full blocks atlas", e);
        }
    }

    private static Set<ResourceLocation> candidates(ResourceManager resources) throws IOException {
        Set<ResourceLocation> candidates = new HashSet<>();
        var displays = resources.listResources("display/blocks", id -> id.getPath().endsWith(".json"));
        for (var entry : displays.entrySet()) {
            Resource resource = entry.getValue();
            if (!PackTextures.SOURCE.equals(resource.sourcePackId())) continue;
            try (Reader reader = resource.openAsReader()) {
                collect(JsonParser.parseReader(reader), candidates);
            } catch (IOException | RuntimeException e) {
                LOGGER.debug("Ignoring unreadable block display {}", entry.getKey(), e);
            }
        }
        if (candidates.isEmpty()) return candidates;
        // Vanilla block and item models may refer to the same sprites, including across namespaces.
        // Never use last reload's baked models, which are still live while this atlas is prepared.
        var models = resources.listResources("models", id -> id.getPath().endsWith(".json"));
        for (Resource model : models.values()) {
            if ("vanilla".equals(model.sourcePackId())) continue;
            try (Reader reader = model.openAsReader()) {
                keepReferenced(CharStreams.toString(reader), candidates);
            }
            if (candidates.isEmpty()) break;
        }
        return candidates;
    }

    static void collect(JsonElement display, Set<ResourceLocation> candidates) {
        if (!display.isJsonObject()) return;
        JsonObject root = display.getAsJsonObject();
        if (MeshTextureIndex.id(root.get("model")) == null) return;
        ResourceLocation texture = MeshTextureIndex.id(root.get("texture"));
        if (texture == null || "minecraft".equals(texture.getNamespace())
                || !texture.getPath().startsWith("block/uv/") || !TexturePolicy.isColorMap(texture.getPath() + ".png")) return;
        candidates.add(texture);
        for (String suffix : List.of("_n", "_s", "_e")) {
            candidates.add(texture.withSuffix(suffix));
        }
    }

    static void keepReferenced(String model, Set<ResourceLocation> candidates) {
        // Most model files cannot reference a candidate. JSON escapes can hide even the slashes.
        if (model.contains("block/uv/") || model.indexOf('\\') >= 0) {
            keepReferenced(JsonParser.parseString(model), candidates);
        }
    }

    private static void keepReferenced(JsonElement value, Set<ResourceLocation> candidates) {
        if (value.isJsonObject()) {
            for (var entry : value.getAsJsonObject().entrySet()) keepReferenced(entry.getValue(), candidates);
        } else if (value.isJsonArray()) {
            for (JsonElement item : value.getAsJsonArray()) keepReferenced(item, candidates);
        } else if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            String name = value.getAsString();
            if (name.contains(":block/uv/")) candidates.remove(ResourceLocation.tryParse(name));
        }
    }

    @Override
    public SpriteSourceType type() {
        return directory.type();
    }

    @Override
    public void run(ResourceManager resources, Output output) {
        FilteredOutput filtered = new FilteredOutput(output, standalone);
        directory.run(resources, filtered);
        if (filtered.skipped != 0) {
            LOGGER.info("TaCZ BCn excluded {} standalone textures from the automatic blocks atlas", filtered.skipped);
        }
    }

    static final class FilteredOutput implements Output {
        final Output delegate;
        final Set<ResourceLocation> standalone;
        int skipped;

        FilteredOutput(Output delegate, Set<ResourceLocation> standalone) {
            this.delegate = delegate;
            this.standalone = standalone;
        }

        @Override
        public void add(ResourceLocation sprite, Resource resource) {
            if (standalone.contains(sprite) && PackTextures.SOURCE.equals(resource.sourcePackId())) {
                skipped++;
                return;
            }
            delegate.add(sprite, resource);
        }

        @Override
        public void add(ResourceLocation sprite, SpriteSupplier supplier) {
            delegate.add(sprite, supplier);
        }

        @Override
        public void removeAll(Predicate<ResourceLocation> test) {
            delegate.removeAll(test);
        }
    }
}

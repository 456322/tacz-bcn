package dev.taczbcn;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.io.StringReader;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class MeshTextureIndexTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void onlyIndexesTaCZDisplaysAndExternalGunPacks() {
        ResourceLocation display = id("external:display/guns/test.json");
        assertTrue(PackTextures.isGunPack(display, () -> "tacz_resources"));
        assertFalse(PackTextures.isGunPack(display, () -> "other_mod"));
        assertTrue(PackTextures.isGunPack(id("tacz:display/guns/test.json"), () -> "overrides"));
    }

    @Test
    public void cachesPackOwnershipUntilTheResourceGenerationChanges() throws Exception {
        ResourceLocation texture = id("external:textures/skins/cached.png");
        var root = temporary.newFolder().toPath();
        try (var resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES,
                List.of(TestResources.pack("test", root)))) {
            MeshTextureIndex.reload(resources, false, false);
            AtomicInteger sourceChecks = new AtomicInteger();
            assertTrue(MeshTextureIndex.isGunPackCached(texture, () -> {
                sourceChecks.incrementAndGet();
                return PackTextures.SOURCE;
            }));
            assertTrue(MeshTextureIndex.isGunPackCached(texture, () -> {
                sourceChecks.incrementAndGet();
                return "other_mod";
            }));
            assertEquals(1, sourceChecks.get());

            MeshTextureIndex.reload(resources, false, false);
            assertFalse(MeshTextureIndex.isGunPackCached(texture, () -> {
                sourceChecks.incrementAndGet();
                return "other_mod";
            }));
            assertEquals(2, sourceChecks.get());
        }
    }

    @Test
    public void streamsDisplayReferencesWithGsonLeniencyAndLastValueSemantics() throws Exception {
        Set<ResourceLocation> indexed = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        MeshTextureIndex.collectDisplay(new StringReader("""
                // Unknown metadata is skipped; duplicate fields retain Gson's last-value behavior.
                { "model": "pack:gun/base", "texture": "pack:skins/first",
                  "metadata": { "very": [1, 2, { "ignored": true }] },
                  "lod": { "model": "pack:gun/low", "texture": "pack:skins/low", "ignored": [1, 2] },
                  "shell": { "model": "pack:shell/old", "model": "pack:shell/brass",
                             "texture": "pack:skins/old", "texture": "pack:skins/brass" },
                  "entity": false,
                  "texture": "pack:skins/base" }
                """), indexed, models);

        ResourceLocation base = id("pack:textures/skins/base.png");
        ResourceLocation low = id("pack:textures/skins/low.png");
        ResourceLocation brass = id("pack:textures/skins/brass.png");
        assertEquals(Set.of(base, low, brass), indexed);
        assertEquals(Set.of(id("pack:gun/base")), models.get(base));
        assertEquals(Set.of(id("pack:gun/low")), models.get(low));
        assertEquals(Set.of(id("pack:shell/brass")), models.get(brass));
    }

    @Test
    public void malformedStreamDoesNotPartiallyAddReferences() throws Exception {
        Set<ResourceLocation> indexed = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        try {
            MeshTextureIndex.collectDisplay(new StringReader("""
                    {"model":"pack:gun/broken", "texture":"pack:skins/broken", "ignored":[
                    """), indexed, models);
            fail("Expected malformed display JSON to be rejected");
        } catch (IOException | RuntimeException expected) {
            assertTrue(indexed.isEmpty());
            assertTrue(models.isEmpty());
        }
    }

    @Test
    public void parallelIndexUsesResolvedPackPriority() throws Exception {
        var lower = temporary.newFolder("lower").toPath();
        var higher = temporary.newFolder("higher").toPath();
        var lowerDisplay = lower.resolve("assets/catalog/display/guns/shared.json");
        var higherDisplay = higher.resolve("assets/catalog/display/guns/shared.json");
        Files.createDirectories(lowerDisplay.getParent());
        Files.createDirectories(higherDisplay.getParent());
        Files.writeString(lowerDisplay, "{\"model\":\"pack:gun/lower\",\"texture\":\"pack:skin/lower\"}");
        Files.writeString(higherDisplay, "{\"model\":\"pack:gun/higher\",\"texture\":\"pack:skin/higher\"}");
        for (int i = 0; i < 128; i++) {
            var display = lower.resolve("assets/catalog/display/guns/item_" + i + ".json");
            Files.createDirectories(display.getParent());
            Files.writeString(display, "{\"model\":\"pack:gun/item_" + i + "\",\"texture\":\"pack:skins/item_" + i + "\"}");
        }

        try (var resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES,
                List.of(TestResources.pack("tacz_resources", lower), TestResources.pack("tacz_resources", higher)))) {
            MeshTextureIndex.reload(resources, true, false);
            assertFalse(PackTextures.isCandidate(id("pack:textures/skin/lower.png")));
            assertTrue(PackTextures.isCandidate(id("pack:textures/skin/higher.png")));
            for (int i = 0; i < 128; i++) {
                assertTrue(PackTextures.isCandidate(id("pack:textures/skins/item_" + i + ".png")));
            }
        }
    }

    @Test
    public void recognizesOnlyTaCZDisplayDirectories() {
        for (String folder : new String[]{"guns", "attachments", "attachment_variants", "slot_adapters",
                "ammo", "blocks"}) {
            assertTrue(MeshTextureIndex.isDisplay("display/" + folder + "/test/gun.json"));
        }
        assertFalse(MeshTextureIndex.isDisplay("other/guns/test.json"));
        assertFalse(MeshTextureIndex.isDisplay("display/guns.json"));
        assertFalse(MeshTextureIndex.isDisplay("display/unsupported/test.json"));
        assertFalse(MeshTextureIndex.isDisplay("display/ammo/test.png"));
    }

    @Test
    public void includesAutoDetectedMeshesAndLodsButNotUiOrEffects() throws IOException {
        Set<ResourceLocation> indexed = new HashSet<>();
        MeshTextureIndex.collectDisplay(new StringReader("""
                {
                  // Mesh Loader auto-detects poly_mesh, without a model_type field.
                  "model": "pack:gun/sample", "texture": "pack:skins/base",
                  "lod": {"model": "pack:gun/low", "texture": "pack:skins/low"},
                  "shell": {"model": "pack:shell", "texture": "pack:casing/brass"},
                  "entity": {"model": "pack:round", "texture": "pack:projectiles/round"},
                  "hud": "pack:skins/ui", "slot": "pack:skins/icon",
                  "muzzle_flash": {"model": "pack:flash", "texture": "pack:skins/flash"}
                }
                """), indexed, new java.util.HashMap<>());
        assertEquals(Set.of(id("pack:textures/skins/base.png"),
                id("pack:textures/skins/low.png"),
                id("pack:textures/casing/brass.png"),
                id("pack:textures/projectiles/round.png")), indexed);
    }

    @Test
    public void skipsInvalidIdsMaterialMapsAndTexturesAlreadyHandledByTaCZ() throws IOException {
        Set<ResourceLocation> indexed = new HashSet<>();
        for (String texture : new String[]{"pack:skins/base_s", "pack:skins/base_n", "pack:skins/base_e",
                "pack:gun/uv/base", "pack:hud/base", "minecraft:entity/pig/pig", "pack:Bad ID", ""}) {
            MeshTextureIndex.collectDisplay(new StringReader("""
                    {"model":"pack:sample", "texture":"%s", "lod":false}
                    """.formatted(texture)), indexed, new java.util.HashMap<>());
        }
        MeshTextureIndex.collectDisplay(new StringReader("""
                {"texture":"pack:other", "entity":{"model": {}, "texture": 3}}
                """), indexed, new java.util.HashMap<>());
        assertTrue(indexed.isEmpty());
    }

    @Test
    public void indexesCharmDefinitionTextureAndItsBedrockModel() throws IOException {
        Set<ResourceLocation> indexed = new HashSet<>();
        Set<ResourceLocation> charms = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        MeshTextureIndex.collectAddon(new StringReader("""
                {"model":"custom_pack:charm/fox", "texture":"custom_pack:skins/fox"}
                """), indexed, models, charms);

        ResourceLocation texture = id("custom_pack:textures/skins/fox.png");
        ResourceLocation model = id("custom_pack:charm/fox");
        assertEquals(Set.of(texture), indexed);
        assertEquals(Set.of(model), models.get(texture));
        assertTrue(charms.contains(texture));
        assertTrue(charms.contains(id("custom_pack:textures/skins/fox_n.png")));
        assertTrue(charms.contains(id("custom_pack:textures/skins/fox_s.png")));
        assertEquals(Set.of(texture), models.keySet());
    }

    @Test
    public void doesNotTreatUiMaterialOrMinecraftTexturesAsCharmColorMaps() throws IOException {
        Set<ResourceLocation> indexed = new HashSet<>();
        Set<ResourceLocation> charms = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        for (String texture : new String[]{"custom_pack:skins/fox_n", "custom_pack:skins/fox_s",
                "custom_pack:skins/fox_e", "custom_pack:gui/fox", "minecraft:entity/pig/pig"}) {
            MeshTextureIndex.collectAddon(new StringReader("""
                    {"model":"custom_pack:charm/fox", "texture":"%s"}
                    """.formatted(texture)), indexed, models, charms);
        }

        assertTrue(indexed.isEmpty());
        assertTrue(models.isEmpty());
        assertTrue(charms.isEmpty());
    }

    @Test
    public void publishesCharmTextureRolesAndClearsThemOnReload() throws Exception {
        assertTrue(MeshTextureIndex.isCharmDefinition("tacz_charms/charms/fox.json"));
        assertTrue(MeshTextureIndex.isCharmDefinition("tacz_charms/charms/custom/fox.json"));
        assertFalse(MeshTextureIndex.isCharmDefinition("tacz_charms/other/fox.json"));
        assertFalse(MeshTextureIndex.isCharmDefinition("tacz_charms/charms/fox.png"));

        ResourceLocation texture = id("custom_pack:textures/skins/fox.png");
        ResourceLocation normal = id("custom_pack:textures/skins/fox_n.png");
        ResourceLocation specular = id("custom_pack:textures/skins/fox_s.png");
        var root = temporary.newFolder().toPath();
        var json = root.resolve("assets/charms_pack/tacz_charms/charms/animal.json");
        var model = root.resolve("assets/custom_pack/geo_models/charms/fox_shape.json");
        Files.createDirectories(json.getParent());
        Files.createDirectories(model.getParent());
        Files.writeString(json, """
                {"texture":"custom_pack:skins/fox","model":"custom_pack:charms/fox_shape"}
                """);
        Files.writeString(model, """
                {"minecraft:geometry":[{"description":{"texture_width":1024,"texture_height":1024},
                  "bones":[{"cubes":[{"size":[2,2,2],"uv":[0,0]}]}]}]}
                """);
        try (var resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES,
                List.of(TestResources.pack("file/charms", root)))) {
            MeshTextureIndex.reload(resources, false, false);
            assertTrue(PackTextures.isCandidate(texture));
            assertTrue(MeshTextureIndex.pixelArt(texture, 1024, 1024, 80, 96));
            assertFalse(MeshTextureIndex.pixelArt(texture, 8192, 8192, 80, 96));
            assertFalse(PackTextures.isCandidate(normal));
            assertFalse(PackTextures.isCandidate(specular));
            for (var file : List.of(texture, normal, specular)) {
                assertTrue(PackTextures.isGunPack(file, () -> "file/override"));
            }
            assertFalse(PackTextures.isGunPack(id("custom_pack:textures/skins/other.png"), () -> "file/override"));

            Files.delete(json);
            MeshTextureIndex.reload(resources, false, false);
            assertFalse(PackTextures.isCandidate(texture));
            assertFalse(MeshTextureIndex.pixelArt(texture, 1024, 1024, 80, 96));
            for (var file : List.of(texture, normal, specular)) {
                assertFalse(PackTextures.isGunPack(file, () -> "file/override"));
            }
        }
    }

    @Test
    public void limitsTacticalTexturesToDeclaredEquipmentWhileTheAddonIsLoaded() throws Exception {
        var root = temporary.newFolder().toPath();
        for (var path : List.of("pack/display/melee/nested/knife", "pack/display/throwable/c4",
                "pack/display/consumable/kit", "lrtactical/display/shield/flash_shield",
                "lrtactical/display/blocks/smith_table", "pack/display/shield/other",
                "pack/display/blocks/other", "minecraft/display/melee/pig")) {
            var file = root.resolve("assets/" + path + ".json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, """
                    {"model":"pack:tools/shared","texture":"skin:tools/%s","slot_texture":"skin:icons/item"}
                    """.formatted(file.getFileName().toString().replace(".json", "")));
        }
        var model = root.resolve("assets/pack/geo_models/tools/shared.json");
        Files.createDirectories(model.getParent());
        Files.writeString(model, """
                {"minecraft:geometry":[{"description":{"texture_width":1024,"texture_height":1024},
                  "bones":[{"cubes":[{"size":[2,2,2],"uv":[0,0]}]}]}]}
                """);
        try (var resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES,
                List.of(TestResources.pack("mod_resources", root)))) {
            for (boolean mesh : new boolean[]{false, true}) {
                MeshTextureIndex.reload(resources, mesh, true);
                for (String name : List.of("knife", "c4", "kit", "flash_shield", "smith_table")) {
                    var base = id("skin:textures/tools/" + name + ".png");
                    assertTrue(PackTextures.isCandidate(base));
                    assertTrue(MeshTextureIndex.pixelArt(base, 1024, 1024, 80, 96));
                    for (String suffix : List.of("", "_n", "_s")) {
                        var file = id("skin:textures/tools/" + name + suffix + ".png");
                        assertTrue(PackTextures.isGunPack(file, () -> "file/override"));
                        assertEquals(suffix.isEmpty(), PackTextures.isCandidate(file));
                    }
                }
                assertFalse(PackTextures.isCandidate(id("skin:textures/tools/other.png")));
                assertFalse(PackTextures.isCandidate(id("skin:textures/tools/pig.png")));
                assertFalse(PackTextures.isCandidate(id("skin:textures/icons/item.png")));
                MeshTextureIndex.reload(resources, mesh, false);
                var knife = id("skin:textures/tools/knife.png");
                assertFalse(PackTextures.isCandidate(knife));
                assertFalse(PackTextures.isGunPack(knife, () -> "mod_resources"));
                assertFalse(MeshTextureIndex.pixelArt(knife, 1024, 1024, 80, 96));
            }
        }
    }

    private static ResourceLocation id(String name) {
        ResourceLocation id = ResourceLocation.tryParse(name);
        assertNotNull(id);
        return id;
    }
}

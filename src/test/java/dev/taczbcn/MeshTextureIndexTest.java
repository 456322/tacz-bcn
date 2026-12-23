package dev.taczbcn;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
    public void includesAutoDetectedMeshesAndLodsButNotUiOrEffects() {
        Set<ResourceLocation> indexed = new HashSet<>();
        MeshTextureIndex.collect(JsonParser.parseString("""
                {
                  // Mesh Loader auto-detects poly_mesh, without a model_type field.
                  "model": "pack:gun/sample", "texture": "pack:skins/base",
                  "lod": {"model": "pack:gun/low", "texture": "pack:skins/low"},
                  "shell": {"model": "pack:shell", "texture": "pack:casing/brass"},
                  "entity": {"model": "pack:round", "texture": "pack:projectiles/round"},
                  "hud": "pack:skins/ui", "slot": "pack:skins/icon",
                  "muzzle_flash": {"model": "pack:flash", "texture": "pack:skins/flash"}
                }
                """), indexed);
        assertEquals(Set.of(id("pack:textures/skins/base.png"),
                id("pack:textures/skins/low.png"),
                id("pack:textures/casing/brass.png"),
                id("pack:textures/projectiles/round.png")), indexed);
    }

    @Test
    public void skipsInvalidIdsMaterialMapsAndTexturesAlreadyHandledByTaCZ() {
        Set<ResourceLocation> indexed = new HashSet<>();
        for (String texture : new String[]{"pack:skins/base_s", "pack:skins/base_n", "pack:skins/base_e",
                "pack:gun/uv/base", "pack:hud/base", "minecraft:entity/pig/pig", "pack:Bad ID", ""}) {
            MeshTextureIndex.collect(JsonParser.parseString("""
                    {"model":"pack:sample", "texture":"%s", "lod":false}
                    """.formatted(texture)), indexed);
        }
        MeshTextureIndex.collect(JsonParser.parseString("""
                {"texture":"pack:other", "entity":{"model": {}, "texture": 3}}
                """), indexed);
        assertTrue(indexed.isEmpty());
    }

    @Test
    public void indexesCharmDefinitionTextureAndItsBedrockModel() {
        Set<ResourceLocation> indexed = new HashSet<>();
        Set<ResourceLocation> charms = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        MeshTextureIndex.collectCharm(JsonParser.parseString("""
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
    public void doesNotTreatUiMaterialOrMinecraftTexturesAsCharmColorMaps() {
        Set<ResourceLocation> indexed = new HashSet<>();
        Set<ResourceLocation> charms = new HashSet<>();
        var models = new java.util.HashMap<ResourceLocation, Set<ResourceLocation>>();
        for (String texture : new String[]{"custom_pack:skins/fox_n", "custom_pack:skins/fox_s",
                "custom_pack:skins/fox_e", "custom_pack:gui/fox", "minecraft:entity/pig/pig"}) {
            MeshTextureIndex.collectCharm(JsonParser.parseString("""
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
            MeshTextureIndex.reload(resources, false);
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
            MeshTextureIndex.reload(resources, false);
            assertFalse(PackTextures.isCandidate(texture));
            assertFalse(MeshTextureIndex.pixelArt(texture, 1024, 1024, 80, 96));
            for (var file : List.of(texture, normal, specular)) {
                assertFalse(PackTextures.isGunPack(file, () -> "file/override"));
            }
        }
    }

    private static ResourceLocation id(String name) {
        ResourceLocation id = ResourceLocation.tryParse(name);
        assertNotNull(id);
        return id;
    }
}

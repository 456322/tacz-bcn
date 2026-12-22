package dev.taczbcn;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class MeshTextureIndexTest {
    @Test
    public void onlyIndexesTaCZDisplaysAndExternalGunPacks() {
        ResourceLocation display = new ResourceLocation("external:display/guns/test.json");
        assertTrue(PackTextures.isGunPack(display, () -> "tacz_resources"));
        assertFalse(PackTextures.isGunPack(display, () -> "other_mod"));
        assertTrue(PackTextures.isGunPack(new ResourceLocation("tacz:display/guns/test.json"), () -> "overrides"));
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
        assertEquals(Set.of(new ResourceLocation("pack:textures/skins/base.png"),
                new ResourceLocation("pack:textures/skins/low.png"),
                new ResourceLocation("pack:textures/casing/brass.png"),
                new ResourceLocation("pack:textures/projectiles/round.png")), indexed);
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
}

package dev.taczbcn;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TexturePolicyTest {
    @Test
    public void tinyTexturesStayOutsideStreamingOnlyWhenBothSidesFit() {
        assertFalse(TexturePolicy.streamable(1, 1));
        assertFalse(TexturePolicy.streamable(64, 64));
        assertFalse(TexturePolicy.streamable(1, 64));
        assertTrue(TexturePolicy.streamable(65, 64));
        assertTrue(TexturePolicy.streamable(64, 65));
        assertTrue(TexturePolicy.streamable(1, 1024));
    }

    @Test
    public void keepsSub1KPixelArtUncompressedEvenWithOldSettings() {
        assertFalse(TexturePolicy.compressible(256, 256, 16));
        assertFalse(TexturePolicy.compressible(1023, 1023, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertTrue(TexturePolicy.compressible(1024, 1024, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertTrue(TexturePolicy.compressible(512, 1024, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertTrue(TexturePolicy.compressible(4096, 2048, TexturePolicy.DEFAULT_MIN_PIXELS));
        assertFalse(TexturePolicy.compressible(1024, 512, 1024 * 1024));
    }

    @Test
    public void allowsModelColorTextures() {
        for (String folder : new String[]{"gun/uv", "gun/lod", "attachment/uv", "attachment/lod",
                "ammo/uv", "ammo_entity", "shell"}) {
            assertTrue(folder, TexturePolicy.isModelTexture("textures/" + folder + "/sub/model.png"));
        }
    }

    @Test
    public void skipsUserInterfaceMaterialMapsAndOtherFolders() {
        for (String path : new String[]{"gun/hud/ak47.png", "gun/slot/ak47.png", "attachment/slot/sight.png",
                "crosshair/dot.png", "gun/uv/ak47_n.png", "gun/uv/ak47_s.png", "gun/uv/ak47_e.png",
                "gun/uv/ak47.png.mcmeta", "gun/uv_other/model.png", "gui/icon.png", "block/uv/stone.png"}) {
            assertFalse(path, TexturePolicy.isModelTexture("textures/" + path));
        }
    }

    @Test
    public void allowsOnlyHudColorMapsAndKeepsUserInterfaceAndMaterialExclusions() {
        for (String path : new String[]{"textures/gun/hud/ak47.png", "textures/gun/hud/skins/ak47.png"}) {
            assertTrue(path, TexturePolicy.isHudTexture(path));
            assertFalse(path, TexturePolicy.isModelTexture(path));
        }
        for (String path : new String[]{"textures/hud/heat_base.png", "textures/gun/uv/ak47.png",
                "textures/gun/hud/ak47_n.png", "textures/gun/hud/ak47_s.png", "textures/gun/hud/ak47_e.png",
                "textures/gun/hud/gui/icon.png", "textures/gun/hud/slot/icon.png",
                "textures/gun/hud/crosshair/dot.png", "textures/gun/hud/ak47.png.mcmeta"}) {
            assertFalse(path, TexturePolicy.isHudTexture(path));
        }
    }
}

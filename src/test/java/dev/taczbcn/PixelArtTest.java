package dev.taczbcn;

import com.google.gson.JsonParser;
import org.junit.Test;

import static org.junit.Assert.*;

public class PixelArtTest {
    private static PixelArt.Counts count(String bone, int width, int height) {
        var model = JsonParser.parseString("""
                {"minecraft:geometry":[{"description":{"texture_width":128,"texture_height":128},
                "bones":[%s]}]}
                """.formatted(bone));
        return PixelArt.count(model.getAsJsonObject(), width, height);
    }

    @Test
    public void strictThresholdsAndEmptyModels() {
        assertFalse(new PixelArt.Counts(0, 0).protectedMap());
        assertFalse(new PixelArt.Counts(8, 10).protectedMap());
        assertTrue(new PixelArt.Counts(81, 100).protectedMap());
        assertTrue(new PixelArt.Counts(1458, 1569).protectedMap());
        assertFalse(new PixelArt.Counts(1458, 1569).protectedMap(93));
        assertTrue(new PixelArt.Counts(1458, 1569).protectedMap(92));
        assertFalse(new PixelArt.Counts(1, 1).protectedMap(100));
        assertEquals(new PixelArt.Counts(1, 2), count("""
                {"cubes":[{"uv":{"north":{"uv_size":[-5,19]},"up":{"uv_size":[8,-12]}}}]}
                """, 128, 128));
    }

    @Test
    public void rescalesBothAxesAndCountsOverlappingFacesSeparately() {
        String bone = """
                {"cubes":[{"uv":{"up":{"uv_size":[1,1]},"down":{"uv_size":[-1,1]}}}]}
                """;
        assertEquals(new PixelArt.Counts(2, 2), count(bone, 1024, 512));
        assertEquals(new PixelArt.Counts(0, 2), count(bone, 1024, 1536));
    }

    @Test
    public void countsSixBoxFacesAndUsesTheAreaOfMeshPolygons() {
        assertEquals(new PixelArt.Counts(4, 6), count("""
                {"cubes":[{"uv":[0,0],"size":[1,8,12]}]}
                """, 128, 128));
        assertEquals(new PixelArt.Counts(1, 2), count("""
                {"poly_mesh":{"normalized_uvs":true,"uvs":[[0,0],[0.0078125,0],[0.0078125,0.0078125],[0,0.0078125]],
                "polys":[[[0,0,0],[1,1,1],[2,2,2]],[[0,0,0],[1,1,1],[2,2,2],[3,3,3]]]}}
                """, 1024, 1536));
    }
}

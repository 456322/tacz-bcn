package dev.taczbcn;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CubeFacesTest {
    @Test
    public void retainsEveryFaceForAnOrdinaryCube() {
        assertEquals(CubeFaces.ALL, CubeFaces.mask(CubeFaces.ALL,
                1, 2, 3, 5, 7, 11, 0));
    }

    @Test
    public void keepsBothFacesOfEachFlatSheet() {
        assertEquals(CubeFaces.EAST | CubeFaces.WEST,
                CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, 0, 4, 5, 0));
        assertEquals(CubeFaces.DOWN | CubeFaces.UP,
                CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, 4, 0, 5, 0));
        assertEquals(CubeFaces.NORTH | CubeFaces.SOUTH,
                CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, 4, 5, 0, 0));
    }

    @Test
    public void removesFacesWhenInflateCollapsesAnAxis() {
        assertEquals(CubeFaces.EAST | CubeFaces.WEST,
                CubeFaces.mask(CubeFaces.ALL, 2, 3, 4, 1, 5, 6, -.5f));
        assertEquals(CubeFaces.DOWN | CubeFaces.UP,
                CubeFaces.mask(CubeFaces.ALL, 2, 3, 4, 5, 1, 6, -.5f));
        assertEquals(CubeFaces.NORTH | CubeFaces.SOUTH,
                CubeFaces.mask(CubeFaces.ALL, 2, 3, 4, 5, 6, 1, -.5f));
    }

    @Test
    public void usesTaCzFloatEndpointsForNearZeroDimensions() {
        // The two endpoint expressions are exactly equal in TaCZ's float
        // constructor, even though the source dimensions are nonzero.
        assertEquals(CubeFaces.EAST | CubeFaces.WEST,
                CubeFaces.mask(CubeFaces.ALL, 1, 2, 3, 1, 4, 5, -.5f));
        assertEquals(CubeFaces.ALL,
                CubeFaces.mask(CubeFaces.ALL, 1, 2, 3, 1.000001f, 4, 5, -.5f));
    }

    @Test
    public void handlesSignedSizesVeryThinSheetsAndInflation() {
        assertEquals(CubeFaces.ALL, CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, -1, 2, 3, 0));
        assertEquals(CubeFaces.UP, CubeFaces.mask(CubeFaces.UP | CubeFaces.NORTH, 0, 0, 0, -1, 0, 3, 0));
        assertEquals(CubeFaces.ALL, CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, Float.MIN_VALUE, 2, 3, 0));
        assertEquals(CubeFaces.ALL, CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, 0, 0, 0, .25f));
        assertEquals(0, CubeFaces.mask(CubeFaces.ALL, 0, 0, 0, 0, 0, 3, 0));
        assertEquals(0, CubeFaces.mask(0, 0, 0, 0, 1, 2, 3, .25f));
    }

    @Test
    public void leavesMalformedNumbersAndUnknownBitsUntouched() {
        int supplied = CubeFaces.ALL | (1 << 10);
        assertEquals(supplied, CubeFaces.mask(supplied, Float.NaN, 0, 0, 0, 0, 0, 0));
        assertEquals(supplied, CubeFaces.mask(supplied, 0, 0, 0, Float.POSITIVE_INFINITY, 0, 0, 0));
        assertEquals(supplied, CubeFaces.mask(supplied, 0, 0, 0, 0, 0, 0, Float.NaN));
        assertEquals(supplied, CubeFaces.mask(supplied, Float.MAX_VALUE, 0, 0, Float.MAX_VALUE, 0, 0, 0));
    }

    @Test
    public void countsAndIndexesKnownFacesInPolygonOrder() {
        for (int mask = 0; mask <= CubeFaces.ALL; mask++) {
            assertEquals(Integer.bitCount(mask), CubeFaces.count(mask));
            int expected = 0;
            for (int slot = 0; slot < 6; slot++) {
                int index = CubeFaces.index(mask, slot);
                if ((mask & (1 << slot)) == 0) {
                    assertEquals(-1, index);
                } else {
                    assertEquals(expected++, index);
                }
            }
            assertEquals(Integer.bitCount(mask), expected);
        }
        assertEquals(-1, CubeFaces.index(CubeFaces.ALL, -1));
        assertEquals(-1, CubeFaces.index(CubeFaces.ALL, 6));
        assertEquals(6, CubeFaces.count(CubeFaces.ALL | (1 << 10)));
    }
}

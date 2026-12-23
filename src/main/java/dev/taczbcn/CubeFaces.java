package dev.taczbcn;

/**
 * Selects the TaCZ cube faces with nonzero area.
 *
 * <p>The bit order follows the polygon array in {@code BedrockCubeBox} and
 * {@code BedrockCubePerFace}: east, west, down, up, north, south.  The
 * calculation uses the same float endpoint operations as TaCZ's cube
 * constructors.  A flat sheet therefore retains the two faces on its plane,
 * which keeps it double sided.</p>
 */
public final class CubeFaces {
    public static final int EAST = 1 << 0;
    public static final int WEST = 1 << 1;
    public static final int DOWN = 1 << 2;
    public static final int UP = 1 << 3;
    public static final int NORTH = 1 << 4;
    public static final int SOUTH = 1 << 5;
    public static final int ALL = EAST | WEST | DOWN | UP | NORTH | SOUTH;

    private CubeFaces() {
    }

    /**
     * A face collapses when either of its two in-plane axes collapses.
     *
     * <p>Unknown or non-finite input is handled conservatively by retaining
     * the supplied mask.  This avoids dropping geometry when a malformed
     * model cannot be classified safely.</p>
     */
    public static int mask(int present, float x, float y, float z,
                           float width, float height, float depth, float inflate) {
        // Preserve the order of TaCZ's float operations, including for negative sizes.
        float x0 = x - inflate, x1 = x + width + inflate;
        float y0 = y - inflate, y1 = y + height + inflate;
        float z0 = z - inflate, z1 = z + depth + inflate;
        if (!Float.isFinite(x0) || !Float.isFinite(x1) || !Float.isFinite(y0)
                || !Float.isFinite(y1) || !Float.isFinite(z0) || !Float.isFinite(z1)) {
            return present;
        }
        int result = present;
        if (y0 == y1 || z0 == z1) result &= ~(EAST | WEST);
        if (x0 == x1 || z0 == z1) result &= ~(DOWN | UP);
        if (x0 == x1 || y0 == y1) result &= ~(NORTH | SOUTH);
        return result;
    }

    /** Returns the number of known cube faces in a mask. */
    public static int count(int mask) {
        return Integer.bitCount(mask & ALL);
    }

    /**
     * Returns the compact face index for a polygon slot, or {@code -1} when
     * the slot is absent or outside TaCZ's six polygon slots.
     */
    public static int index(int mask, int slot) {
        if (slot < 0 || slot > 5) return -1;
        int bit = 1 << slot;
        if ((mask & bit) == 0) return -1;
        return Integer.bitCount(mask & (bit - 1));
    }

}

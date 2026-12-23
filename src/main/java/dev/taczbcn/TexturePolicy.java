package dev.taczbcn;

/** Standard TaCZ color maps and exclusions shared with the Mesh Loader display index. */
final class TexturePolicy {
    static final int DEFAULT_MIN_PIXELS = 128 * 128;

    private TexturePolicy() {}

    static boolean streamable(int width, int height) {
        return width > 64 || height > 64;
    }

    static boolean compressible(int width, int height, int minPixels) {
        return Math.max(width, height) >= 1024 && (long) width * height >= minPixels;
    }

    static boolean isColorMap(String path) {
        return path.endsWith(".png") && !isMaterialMap(path) && !path.contains("/hud/")
                && !isOtherUserInterface(path);
    }

    static boolean streamOnly(String path) {
        return path.endsWith(".png") && !isMaterialMap(path)
                && (path.startsWith("textures/gun/") || path.startsWith("textures/ammo/")
                || path.startsWith("textures/attachment/") || path.startsWith("textures/block/slot/"));
    }

    /** Only TaCZ's per-gun HUD images; the shared PBR and UI exclusions still apply. */
    static boolean isHudTexture(String path) {
        return path.startsWith("textures/gun/hud/") && path.endsWith(".png")
                && !isMaterialMap(path) && !isOtherUserInterface(path);
    }

    static boolean isModelTexture(String path) {
        if (!isColorMap(path)) return false;
        return path.startsWith("textures/gun/uv/") || path.startsWith("textures/gun/lod/")
                || path.startsWith("textures/attachment/uv/") || path.startsWith("textures/attachment/lod/")
                || path.startsWith("textures/ammo/uv/") || path.startsWith("textures/ammo_entity/")
                || path.startsWith("textures/shell/");
    }

    private static boolean isMaterialMap(String path) {
        return path.endsWith("_n.png") || path.endsWith("_s.png") || path.endsWith("_e.png");
    }

    private static boolean isOtherUserInterface(String path) {
        return path.contains("/gui/") || path.contains("/slot/") || path.contains("/crosshair/");
    }
}

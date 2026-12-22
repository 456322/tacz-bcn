package dev.taczbcn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** UV area in the actual PNG, not in the model's authoring units. Each rendered face votes once. */
final class PixelArt {
    record Counts(long small, long faces) {
        boolean protectedMap() {
            return protectedMap(80);
        }
        boolean protectedMap(int percent) {
            return faces > 0 && small * 100 > faces * percent;
        }
    }

    private long small, faces;
    private final int facePixels;

    private PixelArt(int facePixels) {
        this.facePixels = facePixels;
    }

    static Counts count(JsonObject root, int width, int height) {
        return count(root, width, height, 96);
    }

    static Counts count(JsonObject root, int width, int height, int facePixels) {
        var counter = new PixelArt(facePixels);
        if (root.has("minecraft:geometry")) {
            for (var g : root.getAsJsonArray("minecraft:geometry")) {
                var geometry = g.getAsJsonObject();
                var d = geometry.getAsJsonObject("description");
                counter.geometry(geometry, d.get("texture_width").getAsDouble(), d.get("texture_height").getAsDouble(),
                        width, height);
            }
        } else {
            for (var entry : root.entrySet()) {
                if (!entry.getKey().startsWith("geometry.")) continue;
                var g = entry.getValue().getAsJsonObject();
                counter.geometry(g, g.get("texturewidth").getAsDouble(), g.get("textureheight").getAsDouble(),
                        width, height);
            }
        }
        return new Counts(counter.small, counter.faces);
    }

    private void geometry(JsonObject geometry, double u, double v, int width, int height) {
        if (!(u > 0 && v > 0)) throw new IllegalArgumentException("Invalid UV coordinate scale");
        double scale = (double) width * height / (u * v);
        for (var item : geometry.getAsJsonArray("bones")) {
            var bone = item.getAsJsonObject();
            if (bone.has("poly_mesh")) {
                var mesh = bone.getAsJsonObject("poly_mesh");
                boolean normalized = mesh.has("normalized_uvs") && mesh.get("normalized_uvs").getAsBoolean();
                polygons(mesh, normalized ? (double) width * height : scale);
            }
            if (!bone.has("cubes")) continue;
            for (var element : bone.getAsJsonArray("cubes")) {
                var cube = element.getAsJsonObject();
                JsonElement uv = cube.get("uv");
                if (uv == null) continue;
                if (uv.isJsonObject()) {
                    for (var entry : uv.getAsJsonObject().entrySet()) {
                        if (!entry.getValue().isJsonObject()) continue;
                        var size = entry.getValue().getAsJsonObject().getAsJsonArray("uv_size");
                        if (size != null) face(size.get(0).getAsDouble() * size.get(1).getAsDouble() * scale);
                    }
                } else if (uv.isJsonArray()) {
                    var size = cube.getAsJsonArray("size");
                    for (int i = 0; i < 3; i++) {
                        double area = size.get(i).getAsDouble() * size.get((i + 1) % 3).getAsDouble() * scale;
                        face(area);
                        face(area);
                    }
                }
            }
        }
    }

    private void polygons(JsonObject mesh, double scale) {
        var polys = mesh.get("polys");
        var uvs = mesh.getAsJsonArray("uvs");
        if (!polys.isJsonArray()) {
            int step = switch (polys.getAsString()) {
                case "tri_list" -> 3;
                case "quad_list" -> 4;
                default -> throw new IllegalArgumentException("Unsupported polygon layout");
            };
            for (int i = 0; i + step <= uvs.size(); i += step) polygon(uvs, null, i, step, scale);
        } else {
            for (var item : polys.getAsJsonArray()) {
                var indices = item.getAsJsonArray();
                if (indices.size() >= 3) polygon(uvs, indices, 0, indices.size(), scale);
            }
        }
    }

    private void polygon(JsonArray uvs, JsonArray indices, int start, int count, double scale) {
        double twiceArea = 0, lastX = 0, lastY = 0;
        for (int i = 0; i <= count; i++) {
            int vertex = start + i % count;
            int index = indices == null ? vertex : indices.get(vertex).getAsJsonArray().get(2).getAsInt();
            var uv = uvs.get(index).getAsJsonArray();
            double x = uv.get(0).getAsDouble(), y = uv.get(1).getAsDouble();
            twiceArea += lastX * y - lastY * x;
            lastX = x;
            lastY = y;
        }
        face(twiceArea * 0.5 * scale);
    }

    private void face(double area) {
        if (!Double.isFinite(area)) throw new IllegalArgumentException("Invalid UV area");
        if (Math.abs(area) < facePixels) small++;
        faces++;
    }
}

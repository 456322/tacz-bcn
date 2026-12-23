package dev.taczbcn;

import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.server.packs.PathPackResources;

import java.nio.file.Path;

final class TestResources {
    static PathPackResources pack(String name, Path root) {
        return new PathPackResources(name, root, false);
    }

    static SpriteSource.SpriteSupplier supplier() {
        return () -> null;
    }
}

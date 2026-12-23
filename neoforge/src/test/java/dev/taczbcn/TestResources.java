package dev.taczbcn;

import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;

import java.nio.file.Path;
import java.util.Optional;

final class TestResources {
    static PathPackResources pack(String name, Path root) {
        var info = new PackLocationInfo(name, Component.literal(name), PackSource.DEFAULT, Optional.empty());
        return new PathPackResources(info, root);
    }

    static SpriteSource.SpriteSupplier supplier() {
        return loader -> null;
    }
}

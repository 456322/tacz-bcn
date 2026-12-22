package dev.taczbcn;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.fml.ModList;

import java.util.function.Supplier;

/** TaCZ 1.1.8 and 1.2.0 both register external packs through the same resource provider. */
final class PackTextures {
    static final String SOURCE = "tacz_resources";

    private PackTextures() {}

    static boolean isCandidate(ResourceLocation id) {
        return TexturePolicy.isModelTexture(id.getPath()) || MeshTextureIndex.contains(id);
    }

    static boolean isGunPack(ResourceLocation id) {
        return isGunPack(id, () -> Minecraft.getInstance().getResourceManager().getResource(id)
                .map(Resource::sourcePackId).orElse(""));
    }

    static boolean isGunPack(ResourceLocation id, Supplier<String> source) {
        return "tacz".equals(id.getNamespace()) || SOURCE.equals(source.get());
    }

    static void reload(ResourceManager resources) {
        MeshTextureIndex.reload(resources, ModList.get().isLoaded("taczmeshloader"));
    }
}

package dev.taczbcn;

import com.google.gson.JsonParser;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.junit.Test;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class BlockAtlasFilterTest {
    private static final ResourceLocation PRINTER = ResourceLocation.tryParse("halo:block/uv/printer");

    @Test
    public void selectsOnlyNamedBlockDisplaysAndTheirMaterialMaps() {
        Set<ResourceLocation> candidates = new HashSet<>();
        for (String name : new String[]{"halo:block/uv/printer", "halo:block/slot/printer",
                "minecraft:block/uv/stone", "other:block/uv/printer_s", "bad name", "other:item/test"}) {
            BlockAtlasFilter.collect(JsonParser.parseString("""
                    { "model":"halo:block/printer_geo", "texture":"%s" }
                    """.formatted(name)), candidates);
        }
        BlockAtlasFilter.collect(JsonParser.parseString("""
                { "texture":"halo:block/uv/unused" }
                """), candidates);
        assertEquals(Set.of(PRINTER, PRINTER.withSuffix("_n"), PRINTER.withSuffix("_s"),
                PRINTER.withSuffix("_e")), candidates);
    }

    @Test
    public void keepsDirectAndEscapedReferencesInOtherModels() {
        var normal = PRINTER.withSuffix("_n");
        var other = ResourceLocation.tryParse("other:block/uv/printer");
        Set<ResourceLocation> candidates = new HashSet<>(Set.of(PRINTER, normal, other));
        BlockAtlasFilter.keepReferenced("""
                {"textures":{"layer0":"halo:block/uv/printer"},"parts":[{"layer":"halo:block\\/uv\\/printer_n"}]}
                """, candidates);
        assertEquals(Set.of(other), candidates);
    }

    @Test
    public void skipsOnlyTheAutomaticTaCZResourcePreservingOverridesAndExplicitSuppliers() {
        Set<ResourceLocation> added = new HashSet<>();
        var delegate = new SpriteSource.Output() {
            @Override public void add(ResourceLocation sprite, SpriteSource.SpriteSupplier supplier) {
                added.add(sprite);
            }

            @Override public void removeAll(Predicate<ResourceLocation> test) {
                added.removeIf(test);
            }
        };
        var output = new BlockAtlasFilter.FilteredOutput(delegate, Set.of(PRINTER));
        Resource tacz = resource("tacz_resources");
        output.add(PRINTER, tacz);
        assertEquals(1, output.skipped);
        assertTrue(added.isEmpty());
        var slot = ResourceLocation.tryParse("halo:block/slot/printer");
        output.add(slot, tacz);
        output.add(PRINTER, resource("file/override"));
        assertEquals(Set.of(slot, PRINTER), added);
        output.removeAll(PRINTER::equals);
        assertEquals(Set.of(slot), added);
        output.add(PRINTER, TestResources.supplier());
        assertTrue(added.contains(PRINTER));
    }

    private static Resource resource(String pack) {
        return new Resource(TestResources.pack(pack, java.nio.file.Path.of(".")), InputStream::nullInputStream);
    }
}

package dev.taczbcn;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Properties;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class FabricConfigTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void writesDocumentedDefaultsAndLeavesUnchangedFileAlone() throws Exception {
        Path directory = temporaryFolder.newFolder().toPath();
        Fixture fixture = fixture(directory);

        fixture.config().reload();

        assertTrue(fixture.config().isLoaded());
        assertTrue(fixture.enabled().get());
        assertEquals(Integer.valueOf(512), fixture.budget().get());
        assertEquals(Integer.valueOf(4), fixture.copies().get());
        Path file = directory.resolve("taczbcn-client.properties");
        String saved = Files.readString(file);
        assertTrue(saved.contains("enabled - Whether the optimization is enabled"));
        assertTrue(saved.contains("budgetMiB - Texture budget"));
        assertTrue(saved.contains("enabled=true"));

        FileTime sentinel = FileTime.fromMillis(1_700_000_000_000L);
        Files.setLastModifiedTime(file, sentinel);
        fixture.config().reload();

        assertEquals(sentinel, Files.getLastModifiedTime(file));
        assertEquals(saved, Files.readString(file));
    }

    @Test
    public void reloadsValidValuesAndRepairsInvalidValuesWithoutDroppingUnknownKeys() throws Exception {
        Path directory = temporaryFolder.newFolder().toPath();
        Fixture fixture = fixture(directory);
        fixture.config().reload();
        Path file = directory.resolve("taczbcn-client.properties");
        Files.writeString(file, String.join(System.lineSeparator(),
                "enabled=yes", "budgetMiB=999999", "copies=11", "customFlag=keep", ""));

        fixture.config().reload();

        assertTrue(fixture.enabled().get());
        assertEquals(Integer.valueOf(512), fixture.budget().get());
        assertEquals(Integer.valueOf(11), fixture.copies().get());
        Properties saved = new Properties();
        try (var input = Files.newInputStream(file)) {
            saved.load(input);
        }
        assertEquals("true", saved.getProperty("enabled"));
        assertEquals("512", saved.getProperty("budgetMiB"));
        assertEquals("11", saved.getProperty("copies"));
        assertEquals("keep", saved.getProperty("customFlag"));
    }

    private static Fixture fixture(Path directory) {
        FabricConfig.Builder builder = new FabricConfig.Builder();
        Supplier<Boolean> enabled = builder.comment("Whether the optimization is enabled")
                .define("enabled", true);
        Supplier<Integer> budget = builder.comment("Texture budget")
                .defineInRange("budgetMiB", 512, 0, 65536);
        Supplier<Integer> copies = builder.comment("Count")
                .defineInRange("copies", 4, 1, 64);
        return new Fixture(new FabricConfig(directory, builder.build()), enabled, budget, copies);
    }

    private record Fixture(FabricConfig config, Supplier<Boolean> enabled,
                           Supplier<Integer> budget, Supplier<Integer> copies) {}
}

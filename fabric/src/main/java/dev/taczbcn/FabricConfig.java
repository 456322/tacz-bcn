package dev.taczbcn;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Small client configuration shared by the Fabric loader and common code. */
final class FabricConfig {
    private static final System.Logger LOGGER = System.getLogger("TaCZ BCn");
    private static final String FILE_NAME = "taczbcn-client.properties";

    private record Definition(String key, Object defaultValue, Integer minimum, Integer maximum,
                              String comment) {}

    static final class Builder {
        private final List<Definition> definitions = new ArrayList<>();
        private final Map<String, Definition> byKey = new LinkedHashMap<>();
        private final AtomicReference<Map<String, Object>> values = new AtomicReference<>(Map.of());
        private String nextComment = "";

        Builder comment(String comment) {
            nextComment = comment == null ? "" : comment;
            return this;
        }

        Supplier<Boolean> define(String key, boolean defaultValue) {
            return defineValue(key, defaultValue, null, null);
        }

        Supplier<Integer> defineInRange(String key, int defaultValue, int minimum, int maximum) {
            if (minimum > maximum || defaultValue < minimum || defaultValue > maximum) {
                throw new IllegalArgumentException("Invalid range for " + key);
            }
            return defineValue(key, defaultValue, minimum, maximum);
        }

        private <T> Supplier<T> defineValue(String key, T defaultValue, Integer minimum, Integer maximum) {
            if (byKey.containsKey(key)) throw new IllegalArgumentException("Duplicate config key " + key);
            Definition definition = new Definition(key, defaultValue, minimum, maximum, nextComment);
            nextComment = "";
            definitions.add(definition);
            byKey.put(key, definition);
            values.updateAndGet(previous -> {
                Map<String, Object> next = new LinkedHashMap<>(previous);
                next.put(key, defaultValue);
                return Map.copyOf(next);
            });
            return () -> {
                @SuppressWarnings("unchecked") T result = (T) values.get().get(key);
                return result;
            };
        }

        Spec build() {
            return new Spec(List.copyOf(definitions), Map.copyOf(byKey), values);
        }
    }

    record Spec(List<Definition> definitions, Map<String, Definition> byKey,
                AtomicReference<Map<String, Object>> values) {}

    private final Path path;
    private final Spec spec;
    private volatile boolean loaded;

    FabricConfig(Path path, Spec spec) {
        this.path = path.resolve(FILE_NAME);
        this.spec = spec;
    }

    boolean isLoaded() {
        return loaded;
    }

    /** Read the latest settings as one snapshot, keeping old values if reading fails. */
    synchronized void reload() {
        Properties properties = new Properties();
        boolean exists = Files.isRegularFile(path);
        try {
            if (exists) {
                try (InputStream input = Files.newInputStream(path)) {
                    properties.load(input);
                }
            }

            Map<String, Object> replacement = new LinkedHashMap<>();
            boolean needsWrite = !exists;
            for (Definition definition : spec.definitions()) {
                String saved = properties.getProperty(definition.key());
                Object parsed = parse(definition, saved);
                replacement.put(definition.key(), parsed);
                String canonical = parsed.toString();
                if (saved == null || !saved.trim().equalsIgnoreCase(canonical)) {
                    properties.setProperty(definition.key(), canonical);
                    needsWrite = true;
                }
            }
            spec.values().set(Map.copyOf(replacement));
            loaded = true;

            if (needsWrite) store(properties);
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Cannot read TaCZ BCn client configuration " + path, failure);
            if (!loaded) {
                Map<String, Object> defaults = new LinkedHashMap<>();
                spec.definitions().forEach(definition -> defaults.put(definition.key(), definition.defaultValue()));
                spec.values().set(Map.copyOf(defaults));
                loaded = true;
            }
        }
    }

    private static Object parse(Definition definition, String raw) {
        if (raw == null) return definition.defaultValue();
        String value = raw.trim();
        if (definition.defaultValue() instanceof Boolean) {
            if ("true".equalsIgnoreCase(value)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(value)) return Boolean.FALSE;
            return definition.defaultValue();
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < definition.minimum() || parsed > definition.maximum()) return definition.defaultValue();
            return parsed;
        } catch (NumberFormatException invalid) {
            return definition.defaultValue();
        }
    }

    private void store(Properties properties) throws IOException {
        Path parent = path.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, FILE_NAME, ".tmp");
        boolean moved = false;
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                StringBuilder comments = new StringBuilder(
                        "TaCZ BCn client settings. Changes apply after reloading resources (F3+T).\n");
                for (Definition definition : spec.definitions()) {
                    if (!definition.comment().isBlank()) {
                        comments.append(definition.key()).append(" - ")
                                .append(definition.comment().replace('\n', ' ')).append('\n');
                    }
                }
                properties.store(output, comments.toString());
            }
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temporary);
        }
    }
}

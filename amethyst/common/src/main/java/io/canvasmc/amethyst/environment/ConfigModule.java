package io.canvasmc.amethyst.environment;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.proto.Configs;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.util.Properties;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

public final class ConfigModule implements ProfilerModule {
    public static final String ID = "configs";

    private static final Gson GSON = new GsonBuilder()
        .serializeNulls()
        .disableHtmlEscaping()
        .create();

    private final PlatformImplementation platform;

    @Nullable
    private Configs captured;

    public ConfigModule(final PlatformImplementation platform) {
        this.platform = platform;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void start(final ModuleContext context) {
        final ConfigFilter filter = new ConfigFilter(platform.hiddenConfigPaths());
        final Configs.Builder configs = Configs.newBuilder();
        for (final ConfigFile file : platform.configFiles()) {
            if (!Files.isRegularFile(file.path())) {
                continue;
            }

            try (final Reader reader = Files.newBufferedReader(file.path())) {
                final JsonElement parsed = parse(reader, file.format());
                if (parsed == null) {
                    continue;
                }

                filter.apply(parsed);
                configs.addFiles(
                    io.canvasmc.amethyst.proto.ConfigFile.newBuilder()
                        .setPath(file.name())
                        .setJson(GSON.toJson(parsed))
                );
            } catch (final IOException | RuntimeException thrown) {
                // a broken config shouldnt fail the whole report
                context.warn("Couldn't package config \"" + file.name() + "\": " + thrown.getMessage());
            }
        }

        captured = configs.build();
    }

    @Nullable
    @Override
    public Configs write(final ModuleContext context, final Part part) {
        final Configs out = captured;
        captured = null;
        return out;
    }

    @Nullable
    private static JsonElement parse(final Reader reader, final ConfigFile.Format format) throws IOException {
        return switch (format) {
            case PROPERTIES -> {
                final Properties properties = new Properties();
                properties.load(reader);

                final TreeMap<String, String> sorted = new TreeMap<>();
                for (final String key : properties.stringPropertyNames()) {
                    sorted.put(key, properties.getProperty(key));
                }

                yield GSON.toJsonTree(sorted);
            }
            case YAML -> {
                final Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
                yield loaded == null ? null : GSON.toJsonTree(loaded);
            }
            case JSON -> JsonParser.parseReader(reader);
        };
    }
}

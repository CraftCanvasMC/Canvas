package io.canvasmc.amethyst.environment;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class ConfigFilter {

    // always hidden, whatever the platform says, this is not stuff to be shared
    private static final List<String> ALWAYS = List.of(
        "server-ip",
        "motd",
        "resource-pack",
        "resource-pack-sha1",
        "rcon<dot>password",
        "rcon<dot>ip",
        "level-seed",
        "management-server-secret",
        "management-server-tls-keystore-password"
    );

    // one pattern per segment
    private final List<Pattern[]> hidden;

    ConfigFilter(final List<String> extra) {
        this.hidden = Stream.concat(ALWAYS.stream(), extra.stream()).map(ConfigFilter::compile).toList();
    }

    void apply(final JsonElement config) {
        filter(config, hidden, 0);
    }

    private static Pattern[] compile(final String path) {
        return Arrays.stream(path.split("\\."))
            .map((segment) -> Pattern.compile(
                Arrays.stream(segment.replace("<dot>", ".").split("\\*", -1))
                    .map(Pattern::quote)
                    .reduce((a, b) -> a + ".*" + b)
                    .orElse("")))
            .toArray(Pattern[]::new);
    }

    private static void filter(final JsonElement element, final List<Pattern[]> hidden, final int depth) {
        if (!(element instanceof JsonObject object)) {
            return;
        }

        object.entrySet().removeIf((entry) -> {
            final List<Pattern[]> matching = hidden.stream()
                .filter((path) -> path.length > depth && path[depth].matcher(entry.getKey()).matches())
                .toList();
            if (matching.stream().anyMatch((path) -> path.length == depth + 1)) {
                return true;
            }

            if (!matching.isEmpty()) {
                filter(entry.getValue(), matching, depth + 1);
            }

            return false;
        });
    }
}

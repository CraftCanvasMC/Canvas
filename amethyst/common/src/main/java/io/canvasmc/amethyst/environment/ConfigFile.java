package io.canvasmc.amethyst.environment;

import java.nio.file.Path;

/**
 * A config packaged into reports
 *
 * @param name
 *     shown in the report, the path relative to the server directory
 * @param path
 *     where to read it from
 * @param format
 *     how to parse it
 *
 * @author dueris
 */
public record ConfigFile(String name, Path path, Format format) {
    public enum Format {
        PROPERTIES,
        YAML,
        JSON
        // TODO - all formats go HERE, do we need to add more?
    }
}

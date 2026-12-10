package io.canvasmc.amethyst.source;

import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.proto.Source;
import java.util.List;

/**
 * Where sampled code comes from: the server itself, a plugin, a library, etc
 *
 * @author dueris
 */
public record SourceInfo(
    String name,
    String version,
    String description,
    List<String> authors,
    Source.Kind kind
) {
    // the server itself, built per profile so nothing reads the platform before it is set
    public static SourceInfo internals(final PlatformImplementation platform) {
        return new SourceInfo("Server", platform.version(), "", platform.authors(), Source.Kind.KIND_INTERNALS);
    }

    public Source toProto() {
        return Source.newBuilder()
            .setName(name)
            .setVersion(version)
            .setDescription(description)
            .addAllAuthors(authors)
            .setKind(kind)
            .build();
    }
}

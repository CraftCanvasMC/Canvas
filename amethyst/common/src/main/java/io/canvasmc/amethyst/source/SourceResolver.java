package io.canvasmc.amethyst.source;

import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

/**
 * The source resolver for Amethyst. Used for identifying plugins and mods and their sources from their class name
 *
 * @author dueris
 */
public interface SourceResolver {
    SourceResolver INTERNALS_ONLY = new SourceResolver() {
        @Override
        public List<SourceInfo> known() {
            return List.of();
        }

        @Nullable
        @Override
        public SourceInfo identify(final String className) {
            return null;
        }
    };

    /**
     * @return EVERY source the platform knows about, even if the code isnt sampled
     */
    @Unmodifiable
    List<SourceInfo> known();

    /**
     * Identifies the source from the binary class name
     *
     * @param className
     *     the binary class name, like {@code com.example.Plugin$Inner}
     *
     * @return null when it isnt a plugin or library, so it belongs to the server itself
     */
    @Nullable
    SourceInfo identify(final String className);
}

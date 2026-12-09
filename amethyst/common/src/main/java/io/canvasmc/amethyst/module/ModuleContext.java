package io.canvasmc.amethyst.module;

import io.canvasmc.amethyst.ProfileClock;

/**
 * What a running profile gives its modules
 *
 * @author dueris
 */
public interface ModuleContext {

    ProfileClock clock();

    /// Adds a warning to the report metadata
    void warn(final String message);

    /**
     * Whether rows of a handle belong in the repoort. Every handle should be included in "all mode", and the followed
     * region in "area mode"
     *
     * @param handle
     *     the tick handle id
     *
     * @return if it should be kept
     */
    default boolean keeps(final long handle) {
        return true;
    }
}

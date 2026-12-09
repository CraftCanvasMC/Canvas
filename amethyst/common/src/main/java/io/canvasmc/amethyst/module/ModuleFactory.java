package io.canvasmc.amethyst.module;

import io.canvasmc.amethyst.PlatformImplementation;

/**
 * Makes a module for each new profile
 *
 * @author dueris
 */
@FunctionalInterface
public interface ModuleFactory {
    ProfilerModule create(final PlatformImplementation platform);
}

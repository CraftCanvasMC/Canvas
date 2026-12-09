package io.canvasmc.amethyst.module;

import com.google.protobuf.MessageLite;
import org.jspecify.annotations.Nullable;

public interface ProfilerModule {
    String id();

    default void start(final ModuleContext context) {
    }

    default void sample(final ModuleContext context, final long nanoTime) {
    }

    default void stop(final ModuleContext context) {
    }

    @Nullable
    MessageLite write(final ModuleContext context, final Part part);

    default void close(final ModuleContext context) {
    }
}

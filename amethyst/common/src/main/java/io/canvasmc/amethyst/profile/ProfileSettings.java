package io.canvasmc.amethyst.profile;

import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.sampler.SamplerSettings;
import io.canvasmc.amethyst.timeline.FocusArea;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ProfileSettings(
    Path directory,
    @Nullable
    SamplerSettings sampler,
    Duration metricInterval,
    Duration partInterval,
    Duration timeout,
    Collection<String> without,
    int sectionShift,
    @Nullable
    FocusArea focus,
    String startedBy
) {
    public static final Duration DEFAULT_METRIC_INTERVAL = Duration.ofSeconds(1L);

    public ProfileSettings {
        if (!metricInterval.isPositive()) {
            throw new IllegalArgumentException("The metric interval must be positive, got " + metricInterval);
        }

        if (partInterval.compareTo(metricInterval) < 0) {
            throw new IllegalArgumentException(
                "The part interval can't be shorter than the metric interval, got " + partInterval
            );
        }

        if (timeout.isNegative()) {
            throw new IllegalArgumentException("The timeout can't be negative, got " + timeout);
        }

        without = List.copyOf(without);
    }

    // read from the platform each time, never in a constant, so nothing reads it before it is set
    public static Duration defaultPartInterval(final PlatformImplementation platform) {
        return Duration.ofSeconds(platform.partCycleSeconds());
    }
}

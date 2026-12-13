package io.canvasmc.amethyst.sampler;

import java.time.Duration;

/**
 * This is what async-profiler records. Wall is only sampled on game threads, everything else is kept only for game
 * threads unless {@code everything} is set
 *
 * @param cpuInterval
 *     the CPU time between CPU samples
 * @param wallInterval
 *     elapsed time between wall samples
 * @param allocation
 *     whether to also do allocation profiling
 * @param allocationInterval
 *     bytes allocated between samples
 * @param lock
 *     whether to also do lock profiling
 * @param lockThreshold
 *     the shortest lock wait that's sampled
 * @param everything
 *     keep cpu, allocation and lock samples of every thread, not just game threads
 *
 * @author dueris
 */
public record SamplerSettings(
    Duration cpuInterval,
    Duration wallInterval,
    boolean allocation,
    long allocationInterval,
    boolean lock,
    Duration lockThreshold,
    boolean everything
) {
    // spark intervals and threads, but alloc and lock are on by default
    public static final SamplerSettings DEFAULT = new SamplerSettings(
        Duration.ofMillis(4L),
        Duration.ofMillis(4L),
        true,
        524287L, // 512KiB
        true,
        Duration.ofNanos(10_000L),
        false
    );
}

package io.canvasmc.amethyst.sampler;

import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.ProfileClock;
import io.canvasmc.amethyst.ProfilerException;
import io.canvasmc.amethyst.attribution.ThreadIntervals;
import io.canvasmc.amethyst.proto.Samples;
import io.canvasmc.amethyst.sampler.async.AsyncProfilerControl;
import io.canvasmc.amethyst.sampler.jfr.JfrSampleReader;
import io.canvasmc.amethyst.source.SourceTable;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

public final class Sampler {

    private final Set<Thread> gameThreads = ConcurrentHashMap.newKeySet();
    private final SamplerSettings settings;
    private final JfrSampleReader reader;

    private boolean running;

    @Nullable
    private String engine;

    public Sampler(final SamplerSettings settings, final ProfileClock clock, final PlatformImplementation platform) {
        this.settings = settings;
        this.reader = new JfrSampleReader(
            clock,
            settings.cpuInterval().toNanos(),
            settings.wallInterval().toNanos(),
            new SourceTable(platform)
        );
    }

    @Nullable
    public synchronized String start(
        final Path jfr,
        final Collection<Thread> gameThreads,
        final Consumer<String> warn
    ) {
        if (running) {
            throw new ProfilerException("The sampler is already running");
        }

        // start the engine and mark running
        engine = AsyncProfilerControl.start(settings, jfr, warn);
        running = true;

        // add game threads
        for (final Thread thread : gameThreads) {
            addGameThread(thread);
        }

        return engine;
    }

    public synchronized void addGameThread(final Thread thread) {
        if (!running) {
            return;
        }
        gameThreads.add(thread);
        AsyncProfilerControl.addThread(thread);
        reader.addGameThread(thread.threadId());
    }

    /**
     * Finishes the current recording and continues into a new file
     *
     * @param next
     *     the file the recording continues in
     * @param warn
     *     gets the engines that couldn't restart
     */
    public synchronized void rotate(final Path next, final Consumer<String> warn) {
        if (!running) {
            throw new ProfilerException("The sampler isn't running");
        }

        // TODO - log rotation to console?
        AsyncProfilerControl.stop();
        engine = AsyncProfilerControl.start(settings, next, warn);
        for (final Thread thread : gameThreads) {
            if (thread.isAlive()) {
                AsyncProfilerControl.addThread(thread);
            }
            else {
                gameThreads.remove(thread);
            }
        }
    }

    public synchronized void stop() {
        if (!running) {
            throw new ProfilerException("The sampler isn't running");
        }
        AsyncProfilerControl.stop();
        running = false;
    }

    public boolean running() {
        return running;
    }

    @Nullable
    public String engine() {
        // this is null if CPU wasnt sampled
        return engine;
    }

    public void read(
        final Path jfrFile,
        final Collection<ThreadIntervals.View> intervals,
        final LongPredicate keepHandle
    ) {
        try {
            reader.read(jfrFile, intervals, keepHandle);
        } catch (final IOException thrown) {
            throw new ProfilerException("Couldn't read the samples in " + jfrFile + ": " + thrown.getMessage(), thrown);
        }
    }

    public Samples write() {
        return reader.write(engine != null, settings.allocation(), settings.lock());
    }
}

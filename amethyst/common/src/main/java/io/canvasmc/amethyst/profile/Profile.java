package io.canvasmc.amethyst.profile;

import com.google.protobuf.MessageLite;
import io.canvasmc.amethyst.AmethystUtils;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.ProfileClock;
import io.canvasmc.amethyst.ProfilerException;
import io.canvasmc.amethyst.attribution.ThreadIntervals;
import io.canvasmc.amethyst.hooks.HookSession;
import io.canvasmc.amethyst.hooks.ProfilerHooks;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.ModuleRegistry;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.monitor.NetworkModule;
import io.canvasmc.amethyst.proto.Metadata;
import io.canvasmc.amethyst.proto.PartInfo;
import io.canvasmc.amethyst.proto.Report;
import io.canvasmc.amethyst.proto.Section;
import io.canvasmc.amethyst.proto.Settings;
import io.canvasmc.amethyst.sampler.Sampler;
import io.canvasmc.amethyst.sampler.SamplerSettings;
import io.canvasmc.amethyst.sampler.async.AsyncProfilerControl;
import io.canvasmc.amethyst.timeline.Focus;
import io.canvasmc.amethyst.timeline.FocusArea;
import io.canvasmc.amethyst.timeline.TimelineRecorder;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

/**
 * A running profile. Only one runs at a time, it samples and writes its parts on its own thread until stopped
 *
 * @author dueris
 */
public final class Profile {

    private static final AtomicReference<@Nullable Profile> ACTIVE = new AtomicReference<>();
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final String FILE_PREFIX = "amethyst-";

    private final PlatformImplementation platform;
    private final ProfileSettings settings;
    private final ProfileClock clock = ProfileClock.now();
    private final List<ProfilerModule> modules;
    private final TimelineRecorder timeline;

    private final HookSession session;
    private final Context context = new Context();
    private final Path report;
    private final Path parts;
    private final ScheduledExecutorService thread;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final CompletableFuture<Path> finished = new CompletableFuture<>();

    private volatile Metadata.@Nullable StopReason stopReason;

    @Nullable
    private final Sampler sampler;

    // only touched on the profile thread once started
    private int partIndex;
    private long partStart;
    private boolean samplerFailed;

    @Nullable
    private Path jfr;

    @Nullable
    private String cpuEngine;

    private Profile(final PlatformImplementation platform, final ProfileSettings settings) {
        this.platform = platform;
        this.settings = settings;
        this.modules = new ObjectArrayList<>(ModuleRegistry.create(platform, settings.without()));
        this.timeline = new TimelineRecorder(clock, settings.sectionShift(), settings.focus());
        this.sampler = settings.sampler() == null
            ? null
            : new Sampler(settings.sampler(), clock, platform);
        this.session = new HookSession(timeline, sampler, settings.metricInterval().toNanos());
        this.partStart = clock.startNano();

        // note: not SDF, this is threadsafe, no need for sync
        final String date = FILE_DATE.format(
            Instant.ofEpochSecond(0L, clock.startEpochNanos()).atZone(ZoneId.systemDefault())
        );

        Path report = settings.directory().resolve(FILE_PREFIX + date + ReportFiles.REPORT_SUFFIX);
        for (int copy = 2; Files.exists(report); copy++) {
            report = settings.directory().resolve(FILE_PREFIX + date + "-" + copy + ReportFiles.REPORT_SUFFIX);
        }

        final String name = report.getFileName().toString();
        this.report = report;
        this.parts = settings.directory().resolve(
            "." + name.substring(0, name.length() - ReportFiles.REPORT_SUFFIX.length()) + ReportFiles.PARTS_SUFFIX
        );
        this.thread = Executors.newSingleThreadScheduledExecutor((task) -> {
            final Thread out = new Thread(task, "Amethyst Profiler");
            out.setDaemon(true);
            out.setPriority(Thread.NORM_PRIORITY - 1);
            return out;
        });
    }

    @Nullable
    public static Profile active() {
        return ACTIVE.get();
    }

    public static Profile start(final PlatformImplementation platform, final ProfileSettings settings) {
        final Profile profile = new Profile(platform, settings);
        if (!ACTIVE.compareAndSet(null, profile)) {
            profile.thread.shutdownNow();
            throw new ProfilerException("A profile is already running");
        }

        try {
            // we are allowed to start now, begin
            profile.begin();
        } catch (final RuntimeException | IOException thrown) {
            AmethystUtils.LOGGER.error("Profile {} couldn't start", profile.report.getFileName(), thrown);
            profile.abort();
            ACTIVE.compareAndSet(profile, null);
            throw thrown instanceof ProfilerException profiler
                ? profiler
                : new ProfilerException("The profile couldn't start: " + thrown.getMessage(), thrown);
        }

        AmethystUtils.LOGGER.info(
            "Started profile {} for {}, parts every {}s, modules {}, cpu engine {}",
            profile.report.getFileName(),
            profile.settings.startedBy(),
            profile.settings.partInterval().toSeconds(),
            profile.modules.stream().map(ProfilerModule::id).toList(),
            profile.cpuEngine == null ? "none" : profile.cpuEngine
        );
        return profile;
    }

    public static List<Path> recover(final Path directory) {
        final Profile running = ACTIVE.get();
        final List<Path> leftovers = new ObjectArrayList<>();
        final String glob = "." + FILE_PREFIX + "*" + ReportFiles.PARTS_SUFFIX;

        try (final DirectoryStream<Path> dirs = Files.newDirectoryStream(directory, glob)) {
            dirs.forEach(leftovers::add);
        } catch (final NoSuchFileException ignored) {
            return List.of();
        } catch (final IOException ioe) {
            AmethystUtils.LOGGER.warn("Couldn't look for profiles to recover in {}: {}", directory, ioe.getMessage());
            return List.of();
        }

        leftovers.sort(null);
        final List<Path> recovered = new ObjectArrayList<>();
        for (final Path parts : leftovers) {
            if (!Files.isDirectory(parts) || (running != null && running.parts.equals(parts))) {
                continue;
            }

            final String name = parts.getFileName().toString();
            final String base = name.substring(1, name.length() - ReportFiles.PARTS_SUFFIX.length());
            Path report = directory.resolve(base + ReportFiles.REPORT_SUFFIX);
            if (Files.exists(report)) {
                report = directory.resolve(base + "-recovered" + ReportFiles.REPORT_SUFFIX);
            }

            try {
                if (ReportFiles.recover(parts, report)) {
                    AmethystUtils.LOGGER.info("Recovered an unfinished profile into {}", report.getFileName());
                    recovered.add(report);
                }
                else {
                    // crashed before its first part, nothing to keep
                    AmethystUtils.LOGGER.info("Dropped the unfinished profile in {}", parts.getFileName());
                }

                ReportFiles.delete(parts);
            } catch (final IOException | RuntimeException thrown) {
                AmethystUtils.LOGGER.warn("Couldn't recover the profile in {}, its parts are kept", parts, thrown);
            }
        }

        return recovered;
    }

    private void begin() throws IOException {
        Files.createDirectories(parts);

        // modules start first
        modules.removeIf((module) -> {
            try {
                module.start(context);
                return false;
            } catch (final RuntimeException thrown) {
                context.warn("The " + module.id() + " module couldn't start and was left out: " + thrown.getMessage());
                return true;
            }
        });

        if (sampler != null) {
            jfr = jfr(0);
            cpuEngine = sampler.start(jfr, List.of(), context::warn);
        }

        // the network hooks find their module through the session
        session.setupNetwork(module(NetworkModule.class));

        // install the session
        ProfilerHooks.install(session);

        final long metric = settings.metricInterval().toNanos();
        final long part = settings.partInterval().toNanos();

        // schedule samples and part rotation
        thread.scheduleAtFixedRate(this::sample, metric, metric, TimeUnit.NANOSECONDS);
        thread.scheduleAtFixedRate(this::cyclePart, part, part, TimeUnit.NANOSECONDS);

        // if timeout is set, we need to schedule the timeout
        if (settings.timeout().isPositive()) {
            thread.schedule(
                () -> stop(Metadata.StopReason.STOP_REASON_TIMEOUT),
                settings.timeout().toNanos(),
                TimeUnit.NANOSECONDS
            );
        }
    }

    // undo a start that failed half way
    private void abort() {
        ProfilerHooks.uninstall(session);
        thread.shutdownNow();
        if (sampler != null && sampler.running()) {
            sampler.stop();
        }

        modules.forEach((module) -> module.close(context));
        try {
            ReportFiles.delete(parts);
        } catch (final IOException ignored) {
            // the parts folder is empty, recovery skips it
        }
    }

    public CompletableFuture<Path> stop(final Metadata.StopReason reason) {
        if (stopping.compareAndSet(false, true)) {
            stopReason = reason;
            AmethystUtils.LOGGER.info("Stopping profile {} ({})", report.getFileName(), reason);
            thread.execute(() -> finish(reason));
        }

        return finished;
    }

    public CompletableFuture<Path> cancel() {
        if (stopping.compareAndSet(false, true)) {
            AmethystUtils.LOGGER.info("Cancelling profile {}", report.getFileName());
            thread.execute(this::discard);
        }

        return finished;
    }

    public CompletableFuture<Path> finished() {
        return finished;
    }

    public Metadata.@Nullable StopReason stopReason() {
        return stopReason;
    }

    public int parts() {
        return partIndex;
    }

    public LongList focusChain() {
        return timeline.focusChain();
    }

    public Path report() {
        return report;
    }

    public boolean stopping() {
        return stopping.get();
    }

    public ProfileClock clock() {
        return clock;
    }

    public ProfileSettings settings() {
        return settings;
    }

    @Unmodifiable
    public List<String> warnings() {
        return context.warnings();
    }

    private void sample() {
        if (stopping.get()) {
            return;
        }

        final long now = System.nanoTime();
        for (final ProfilerModule module : modules) {
            try {
                module.sample(context, now);
            } catch (final Throwable thrown) {
                context.warn("The " + module.id() + " module failed to sample: " + thrown);
            }
        }
    }

    private void cyclePart() {
        try {
            writePart(false);
        } catch (final Throwable thrown) {
            context.warn("Couldn't cycle part " + partIndex + ": " + thrown);
        }
    }

    private void writePart(final boolean last) {
        if (stopping.get() && !last) {
            return;
        }

        final long now = System.nanoTime();
        final Part part = new Part(partIndex, partStart, now, last);
        final Report.Builder out = Report.newBuilder().setFormatVersion(ReportFiles.FORMAT_VERSION)
            .addSections(ReportFiles.section(
                ReportFiles.PART_INFO, PartInfo.newBuilder()
                    .setIndex(part.index())
                    .setFromMicros(clock.sinceStartMicros(part.fromNano()))
                    .setToMicros(clock.sinceStartMicros(part.toNano()))
                    .build()
            ));

        if (part.first()) {
            // include the start metadata so a recovered report knows
            // about the profile if the server dies before it stops
            out.addSections(ReportFiles.section(ReportFiles.START_METADATA, startMetadata().build()));
        }

        if (sampler != null && !samplerFailed) {
            samples(out, now, last);
        }

        out.addSections(ReportFiles.section(ReportFiles.TIMELINE, timeline.write()));
        for (final ProfilerModule module : modules) {
            try {
                final MessageLite written = module.write(context, part);
                if (written != null) {
                    out.addSections(ReportFiles.section(module.id(), written));
                }
            } catch (final Throwable thrown) {
                context.warn("The " + module.id() + " module failed to write part " + part.index() + ": " + thrown);
            }
        }

        try {
            ReportFiles.writePart(parts, part.index(), out.build());
        } catch (final IOException ioe) {
            context.warn("Couldn't write part " + part.index() + ": " + ioe.getMessage());
        }

        if (!last) {
            final long seconds = TimeUnit.NANOSECONDS.toSeconds(part.toNano() - part.fromNano());
            final Path name = report.getFileName();
            AmethystUtils.LOGGER.info("Profiler cycled part {} of {} ({}s)", part.index(), name, seconds);
        }

        partIndex++;
        partStart = now;
    }

    // ends the recording of this part, continues into the next one unless it's the last, and reads it
    private void samples(final Report.Builder out, final long now, final boolean last) {
        final Sampler sampler = this.sampler;
        final Path recorded = jfr;
        if (sampler == null || recorded == null) {
            return;
        }

        try {
            if (last) {
                // stop sampler, dont rotate
                sampler.stop();
            }
            else {
                jfr = jfr(partIndex + 1);
                sampler.rotate(jfr, context::warn);
            }
        } catch (final ProfilerException thrown) {
            context.warn("The sampler stopped early: " + thrown.getMessage());
            samplerFailed = true;
            if (sampler.running()) {
                try {
                    sampler.stop();
                } catch (final ProfilerException ignored) {
                    // already stopped
                }
            }
        }

        try {
            sampler.read(
                recorded,
                session.threads().stream().map(ThreadIntervals::view).toList(),
                timeline.keepHandle()
            );
            out.addSections(ReportFiles.section(ReportFiles.SAMPLES, sampler.write()));
        } catch (final Throwable thrown) {
            context.warn("Couldn't read the samples of part " + partIndex + ": " + thrown);
        }

        // samples of the next part are all after now
        for (final ThreadIntervals intervals : session.threads()) {
            intervals.wipe(now);
        }

        try {
            Files.deleteIfExists(recorded);
        } catch (final IOException ignored) {
            // the parts folder goes at the end anyway
        }
    }

    private void finish(final Metadata.StopReason reason) {
        try {
            // no hooks touch anything from here on
            ProfilerHooks.uninstall(session);
            for (final ProfilerModule module : modules) {
                try {
                    module.stop(context);
                } catch (final Throwable thrown) {
                    context.warn("The " + module.id() + " module failed to stop: " + thrown);
                }
            }

            writePart(true);
            for (final ProfilerModule module : modules) {
                try {
                    module.close(context);
                } catch (final Throwable thrown) {
                    context.warn("The " + module.id() + " module failed to close: " + thrown);
                }
            }

            // now we need to stitch, delete, and complete
            final long end = System.nanoTime();
            final Section metadata = ReportFiles.section(ReportFiles.METADATA, metadata(reason, end));
            ReportFiles.stitch(parts, List.of(metadata), report);
            ReportFiles.delete(parts);
            AmethystUtils.LOGGER.info(
                "Saved profile {} ({} parts, {}s)",
                report,
                partIndex,
                TimeUnit.NANOSECONDS.toSeconds(end - clock.startNano())
            );
            finished.complete(report);
        } catch (final IOException | RuntimeException thrown) {
            final String message = "Profile {} couldn't be saved, its parts are kept in {}";
            AmethystUtils.LOGGER.error(message, report.getFileName(), parts, thrown);
            finished.completeExceptionally(thrown);
        } finally {
            ACTIVE.compareAndSet(this, null);
            thread.shutdown();
        }
    }

    private void discard() {
        try {
            ProfilerHooks.uninstall(session);
            if (sampler != null && sampler.running()) {
                sampler.stop();
            }

            for (final ProfilerModule module : modules) {
                try {
                    module.stop(context);
                    module.close(context);
                } catch (final Throwable thrown) {
                    AmethystUtils.LOGGER.warn("The {} module failed to stop", module.id(), thrown);
                }
            }

            ReportFiles.delete(parts);
        } catch (final IOException | RuntimeException thrown) {
            AmethystUtils.LOGGER.warn("Couldn't delete the parts of the cancelled profile in {}", parts, thrown);
        } finally {
            ACTIVE.compareAndSet(this, null);
            thread.shutdown();
            finished.cancel(false);
        }
    }

    private static Metadata.Mode mode(@Nullable final Focus focus) {
        return switch (focus) {
            case null -> Metadata.Mode.MODE_ALL;
            case FocusArea ignored -> Metadata.Mode.MODE_AREA;
            case Focus.GlobalTick ignored -> Metadata.Mode.MODE_GLOBAL_TICK;
        };
    }

    private Metadata.Builder startMetadata() {
        final Settings.Builder recorded = Settings.newBuilder()
            .setTimeoutMs(settings.timeout().toMillis())
            .setMetricIntervalMs(settings.metricInterval().toMillis())
            .setPartIntervalMs(settings.partInterval().toMillis());
        final SamplerSettings sampled = settings.sampler();
        if (sampled != null) {
            recorded.setCpuIntervalNs(sampled.cpuInterval().toNanos())
                .setWallIntervalNs(sampled.wallInterval().toNanos())
                .setAllocationEnabled(sampled.allocation())
                .setAllocationInterval(sampled.allocationInterval())
                .setLockEnabled(sampled.lock())
                .setLockThresholdNs(sampled.lockThreshold().toNanos());
        }

        final Metadata.Builder out = Metadata.newBuilder()
            .setStartEpochMillis(clock.startEpochNanos() / 1_000_000L)
            .setStartNanoTime(clock.startNano())
            .setPlatformName(platform.name())
            .setPlatformVersion(platform.version())
            .setMode(mode(settings.focus()))
            .setSettings(recorded)
            .setStartedBy(settings.startedBy())
            .addAllWarnings(context.warnings())
            .addAllModules(modules.stream().map(ProfilerModule::id).toList());

        if (sampler != null) {
            out.setAsyncProfilerVersion(AsyncProfilerControl.version());
        }

        if (cpuEngine != null) {
            out.setCpuEngine(cpuEngine);
        }

        if (settings.focus() instanceof FocusArea area) {
            out.setFocusArea(area.toProto());
        }

        return out;
    }

    private Metadata metadata(final Metadata.StopReason reason, final long end) {
        final long endEpochMillis =
            clock.startEpochNanos() / 1_000_000L + TimeUnit.NANOSECONDS.toMillis(end - clock.startNano());
        final Metadata.Builder out = startMetadata()
            .clearWarnings()
            .addAllWarnings(context.warnings())
            .setEndEpochMillis(endEpochMillis)
            .setDurationMicros(clock.sinceStartMicros(end))
            .setStopReason(reason)
            .setParts(partIndex);

        if (settings.focus() != null) {
            out.addAllFocusChain(timeline.focusChain());
        }

        return out.build();
    }

    private Path jfr(final int part) {
        return ReportFiles.partFile(parts, part, ".jfr");
    }

    @SuppressWarnings("SameParameterValue")
    @Nullable
    private <M extends ProfilerModule> M module(final Class<M> type) {
        for (final ProfilerModule module : modules) {
            if (type.isInstance(module)) {
                return type.cast(module);
            }
        }

        return null;
    }

    private final class Context implements ModuleContext {
        private final Set<String> warnings = Collections.synchronizedSet(new LinkedHashSet<>());

        @Override
        public ProfileClock clock() {
            return clock;
        }

        @Override
        public void warn(final String message) {
            // every warning reaches the console once, repeats only go to the report
            if (warnings.add(message)) {
                AmethystUtils.LOGGER.warn(message);
            }
        }

        @Override
        public boolean keeps(final long handle) {
            return timeline.keeps(handle);
        }

        @Unmodifiable
        private List<String> warnings() {
            synchronized (warnings) {
                return List.copyOf(warnings);
            }
        }
    }
}

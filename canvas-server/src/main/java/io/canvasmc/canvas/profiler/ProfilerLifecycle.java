package io.canvasmc.canvas.profiler;

import com.mojang.logging.LogUtils;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.profile.Profile;
import io.canvasmc.amethyst.proto.Metadata;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;

@NullMarked
public final class ProfilerLifecycle {

    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static final long SHUTDOWN_WAIT_SECONDS = 30L;

    private ProfilerLifecycle() {
    }

    public static Path directory() {
        return PlatformImplementation.get().directory().resolve("profiles");
    }

    public static void recover() {
        try {
            Profile.recover(directory());
        } catch (final RuntimeException thrown) {
            LOGGER.warn("Couldn't recover unfinished profiles", thrown);
        }
    }

    public static void shutdown() {
        final Profile profile = Profile.active();
        if (profile == null) {
            return;
        }

        LOGGER.info("Saving the running profile before shutting down...");
        try {
            profile.stop(Metadata.StopReason.STOP_REASON_SHUTDOWN).get(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (final CancellationException ignored) {
        } catch (final TimeoutException timeout) {
            // its parts stay on disk, the next start recovers them
            LOGGER.warn("The profile took over {}s to save, it will be recovered on the next start", SHUTDOWN_WAIT_SECONDS);
        } catch (final ExecutionException thrown) {
            // the profile already logged why
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}

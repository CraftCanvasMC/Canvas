package io.canvasmc.amethyst.environment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

// small reads of the host the environment modules need, every one falls back instead of throwing
final class HostProbe {

    static final String OS = System.getProperty("os.name", "unknown");
    static final boolean IS_LINUX = OS.toLowerCase(Locale.ROOT).contains("linux");
    static final boolean IS_MAC = OS.toLowerCase(Locale.ROOT).contains("mac");

    private HostProbe() {
    }

    static double maxFrequencyMhz() {
        final Path frequency = Path.of("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq");
        return IS_LINUX ? parse(firstLine(frequency), 0L) / 1000.0 : 0.0;
    }

    static String distribution() {
        if (IS_LINUX) {
            return lines(Path.of("/etc/os-release")).stream()
                .filter((line) -> line.startsWith("PRETTY_NAME="))
                .map((line) -> line.substring("PRETTY_NAME=".length()).replace("\"", ""))
                .findFirst()
                .orElse(OS);
        }

        final String mac = IS_MAC ? exec("sw_vers", "-productVersion") : null;
        return mac == null ? OS : "macOS " + mac;
    }

    static List<String> lines(final Path path) {
        try {
            return Files.isReadable(path) ? Files.readAllLines(path) : List.of();
        } catch (final IOException ignored) {
            return List.of();
        }
    }

    @Nullable
    static String firstLine(final Path path) {
        final List<String> lines = lines(path);
        return lines.isEmpty() ? null : lines.getFirst();
    }

    static long parse(
        @Nullable
        final String value,
        final long fallback
    ) {
        try {
            return value == null ? fallback : Long.parseLong(value.trim());
        } catch (final NumberFormatException ignored) {
            return fallback;
        }
    }

    @Nullable
    static String exec(final String... command) {
        try {
            final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(2L, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }

            return new String(process.getInputStream().readAllBytes()).trim();
        } catch (final IOException ignored) {
            return null;
        } catch (final InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}

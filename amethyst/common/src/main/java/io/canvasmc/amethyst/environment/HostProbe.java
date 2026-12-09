package io.canvasmc.amethyst.environment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

@SuppressWarnings("SameParameterValue")
@ApiStatus.Internal
public final class HostProbe {

    private HostProbe() {
    }

    static double maxFrequencyMhz() {
        final Path frequency = Path.of("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq");
        return CpuTopology.IS_LINUX ? parse(firstLine(frequency), 0L) / 1000.0 : 0.0;
    }

    static String distribution() {
        if (CpuTopology.IS_LINUX) {
            return lines(Path.of("/etc/os-release")).stream()
                .filter((line) -> line.startsWith("PRETTY_NAME="))
                .map((line) -> line.substring("PRETTY_NAME=".length()).replace("\"", ""))
                .findFirst()
                .orElse(CpuTopology.OS);
        }

        final String mac = CpuTopology.IS_MAC ? exec("sw_vers", "-productVersion") : null;
        return mac == null ? CpuTopology.OS : "macOS " + mac;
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

    private static String orElse(
        @Nullable
        final String value,
        final String fallback
    ) {
        return value == null ? fallback : value;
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

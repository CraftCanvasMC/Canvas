package io.canvasmc.amethyst.environment;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.VisibleForTesting;

/**
 * The machines CPUs: the model, and on linux every online logical cpu with its core, socket and cache ids, etc
 *
 * @param model
 *     the cpu model name, "unknown" if the os doesnt say
 * @param physicalCores
 *     distinct cores over every socket, the logical count when unknown
 * @param cpus
 *     the online logical cpus by id, empty when not linux
 *
 * @author dueris
 */
public record CpuTopology(
    String model,
    @Range(from = 1, to = Integer.MAX_VALUE)
    int physicalCores,
    @Unmodifiable
    List<LogicalCpu> cpus
) {
    public static final int UNKNOWN = -1;

    private static final Path SYS_CPU = Path.of("/sys/devices/system/cpu");
    private static final Path CPU_INFO = Path.of("/proc/cpuinfo");

    public static boolean available() {
        return HostProbe.IS_LINUX;
    }

    public static CpuTopology read() {
        if (HostProbe.IS_LINUX) {
            return readLinux(SYS_CPU, CPU_INFO);
        }

        final int logical = Runtime.getRuntime().availableProcessors();
        if (HostProbe.IS_MAC) {
            final String model = HostProbe.exec("sysctl", "-n", "machdep.cpu.brand_string");
            final long physical = HostProbe.parse(HostProbe.exec("sysctl", "-n", "hw.physicalcpu"), logical);
            return new CpuTopology(model == null ? "unknown" : model, (int) physical, List.of());
        }

        return new CpuTopology("unknown", logical, List.of());
    }

    @VisibleForTesting
    public static CpuTopology readLinux(final Path sysCpu, final Path cpuInfo) {
        final String model = HostProbe.lines(cpuInfo).stream()
            .filter((line) -> line.startsWith("model name"))
            .map((line) -> line.substring(line.indexOf(':') + 1).trim())
            .findFirst()
            .orElse("unknown");

        final List<LogicalCpu> cpus = new ObjectArrayList<>();
        for (final int id : online(sysCpu)) {
            final Path cpu = sysCpu.resolve("cpu" + id);
            final Object2IntMap<String> caches = new Object2IntOpenHashMap<>();
            caches.defaultReturnValue(UNKNOWN);

            try (final DirectoryStream<Path> indexes = Files.newDirectoryStream(cpu.resolve("cache"), "index*")) {
                for (final Path index : indexes) {
                    final String level = HostProbe.firstLine(index.resolve("level"));
                    final String type = HostProbe.firstLine(index.resolve("type"));
                    caches.put(level + type, readInt(index.resolve("id")));
                }
            } catch (final IOException _) {
                // no cache info for this cpu
            }

            cpus.add(new LogicalCpu(
                id,
                readInt(cpu.resolve("topology/core_id")),
                readInt(cpu.resolve("topology/physical_package_id")),
                caches.getInt("1Data"),
                caches.getInt("1Instruction"),
                caches.getInt("2Unified"),
                caches.getInt("3Unified")
            ));
        }

        final long cores = cpus.stream()
            .filter((cpu) -> cpu.core() != UNKNOWN)
            .map((cpu) -> cpu.socket() + ":" + cpu.core())
            .distinct()
            .count();
        return new CpuTopology(model, cores == 0L ? cpus.size() : (int) cores, List.copyOf(cpus));
    }

    public String report() {
        final StringBuilder out = new StringBuilder("CPU Model: ")
            .append(model)
            .append('\n')
            .append("====================================\n")
            .append(String.format(Locale.ROOT, "%-5s %-6s %-7s %s%n", "CPU", "CORE", "SOCKET", "L1d:L1i:L2:L3"));
        for (final LogicalCpu cpu : cpus) {
            out.append(String.format(
                Locale.ROOT,
                "%-5d %-6s %-7s %s:%s:%s:%s%n",
                cpu.id(),
                id(cpu.core()),
                id(cpu.socket()),
                id(cpu.l1d()),
                id(cpu.l1i()),
                id(cpu.l2()),
                id(cpu.l3())
            ));
        }

        return out.toString();
    }

    private static IntList online(final Path sysCpu) {
        final String online = HostProbe.firstLine(sysCpu.resolve("online"));
        final IntList ids = new IntArrayList();

        try {
            for (final String range : online == null ? new String[0] : online.trim().split(",")) {
                final String[] bounds = range.split("-");
                final int first = Integer.parseInt(bounds[0]);
                final int last = Integer.parseInt(bounds[bounds.length - 1]);
                for (int id = first; id <= last; id++) {
                    ids.add(id);
                }
            }
        } catch (final NumberFormatException _) {
            ids.clear();
        }

        if (ids.isEmpty()) {
            for (int id = 0; id < Runtime.getRuntime().availableProcessors(); id++) {
                ids.add(id);
            }
        }

        return ids;
    }

    private static int readInt(final Path path) {
        return (int) HostProbe.parse(HostProbe.firstLine(path), UNKNOWN);
    }

    private static String id(final int id) {
        return id == UNKNOWN ? "?" : Integer.toString(id);
    }

    public record LogicalCpu(int id, int core, int socket, int l1d, int l1i, int l2, int l3) { }
}

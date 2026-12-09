package io.canvasmc.amethyst.environment;

import com.sun.management.OperatingSystemMXBean;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.proto.SystemInfo;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

public final class SystemModule implements ProfilerModule {
    public static final String ID = "system";

    private final PlatformImplementation platform;

    public SystemModule(final PlatformImplementation platform) {
        this.platform = platform;
    }

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public SystemInfo write(final ModuleContext context, final Part part) {
        if (!part.first()) {
            return null;
        }

        final OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        final RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        final MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        final String arch = System.getProperty("os.arch", "unknown");
        final String version = System.getProperty("os.version", "unknown");
        final int logical = Runtime.getRuntime().availableProcessors();
        final CpuTopology topology = CpuTopology.read();

        final SystemInfo.Builder info = SystemInfo.newBuilder()
            .setCpu(SystemInfo.Cpu.newBuilder()
                        .setModel(topology.model())
                        .setLogicalCores(logical)
                        .setPhysicalCores(topology.physicalCores())
                        .setArch(arch)
                        .setMaxFrequencyMhz(HostProbe.maxFrequencyMhz())
                        .addAllTopology(topology.cpus().stream().map((cpu) -> SystemInfo.LogicalCpu.newBuilder()
                            .setId(cpu.id())
                            .setCore(cpu.core())
                            .setSocket(cpu.socket())
                            .setL1D(cpu.l1d())
                            .setL1I(cpu.l1i())
                            .setL2(cpu.l2())
                            .setL3(cpu.l3())
                            .build()).toList()))
            .setMemory(SystemInfo.Memory.newBuilder()
                           .setPhysicalTotal(os.getTotalMemorySize())
                           .setPhysicalFree(os.getFreeMemorySize())
                           .setSwapTotal(os.getTotalSwapSpaceSize())
                           .setSwapFree(os.getFreeSwapSpaceSize()))
            .setOs(SystemInfo.Os.newBuilder()
                       .setName(CpuTopology.OS)
                       .setVersion(version)
                       .setArch(arch)
                       .setDistribution(HostProbe.distribution())
                       .setKernel(version)
                       .setLoadAverage(os.getSystemLoadAverage()))
            .setJvm(SystemInfo.Jvm.newBuilder()
                        .setVmName(runtime.getVmName())
                        .setVmVendor(runtime.getVmVendor())
                        .setVmVersion(runtime.getVmVersion())
                        .setJavaVersion(System.getProperty("java.version", "unknown"))
                        .setRuntimeVersion(Runtime.version().toString())
                        .addAllInputArguments(runtime.getInputArguments())
                        .setStartEpochMillis(runtime.getStartTime())
                        .setUptimeMs(runtime.getUptime())
                        .addAllGarbageCollectors(ManagementFactory.getGarbageCollectorMXBeans().stream()
                                                     .map(GarbageCollectorMXBean::getName)
                                                     .toList())
                        .setHeapInit(heap.getInit())
                        .setHeapMax(heap.getMax())
                        .setAvailableProcessors(logical));

        final Path directory = platform.directory();
        try {
            final FileStore store = Files.getFileStore(directory);
            info.addDisks(
                SystemInfo.Disk.newBuilder()
                    .setPath(directory.toAbsolutePath().toString())
                    .setTotal(store.getTotalSpace())
                    .setUsable(store.getUsableSpace())
            );
        } catch (final IOException ioe) {
            context.warn("Couldn't read the disk of " + directory + ": " + ioe.getMessage());
        }

        return info.build();
    }
}

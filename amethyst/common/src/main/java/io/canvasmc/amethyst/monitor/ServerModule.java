package io.canvasmc.amethyst.monitor;

import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.proto.Server;
import io.canvasmc.amethyst.proto.ServerSample;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.util.List;
import java.util.function.ToLongFunction;

public final class ServerModule implements ProfilerModule {
    public static final String ID = "server";

    private final PlatformImplementation platform;
    private final List<String> metricNames;

    private final OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private final MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    private final List<MemoryPoolMXBean> pools = ManagementFactory.getMemoryPoolMXBeans();
    private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();

    private Server.Builder part = Server.newBuilder();
    private long lastAllocated;
    private long lastGcCount;
    private long lastGcTime;

    public ServerModule(final PlatformImplementation platform) {
        this.platform = platform;
        this.metricNames = List.copyOf(platform.serverMetricNames());
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void start(final ModuleContext context) {
        final long allocated = allocated();
        if (allocated < 0L) {
            context.warn("The JVM doesn't report thread allocation, server allocation is always 0");
        }

        lastAllocated = allocated;
        lastGcCount = collectors(GarbageCollectorMXBean::getCollectionCount);
        lastGcTime = collectors(GarbageCollectorMXBean::getCollectionTime);
    }

    @Override
    public void sample(final ModuleContext context, final long nanoTime) {
        final MemoryUsage heap = memory.getHeapMemoryUsage();
        final long allocated = allocated();
        final long gcCount = collectors(GarbageCollectorMXBean::getCollectionCount);
        final long gcTime = collectors(GarbageCollectorMXBean::getCollectionTime);

        final ServerSample.Builder sample = ServerSample.newBuilder()
            .setTimeMicros(context.clock().sinceStartMicros(nanoTime))
            .setProcessCpu(Math.max(0.0, os.getProcessCpuLoad()))
            .setSystemCpu(Math.max(0.0, os.getCpuLoad()))
            .setHeapUsed(heap.getUsed())
            .setHeapCommitted(heap.getCommitted())
            .setHeapMax(heap.getMax())
            .setNonHeapUsed(memory.getNonHeapMemoryUsage().getUsed())
            .setAllocated(allocated < 0L ? 0L : allocated - lastAllocated)
            .setThreadCount(threads.getThreadCount())
            .setDaemonThreadCount(threads.getDaemonThreadCount())
            .setPhysicalFree(os.getFreeMemorySize())
            .setLoadAverage(os.getSystemLoadAverage())
            .setGcCount(gcCount - lastGcCount)
            .setGcTimeMs(gcTime - lastGcTime);

        for (final MemoryPoolMXBean pool : pools) {
            // null once the pool is no longer valid
            final MemoryUsage usage = pool.getUsage();
            sample
                .addPoolUsed(usage == null ? 0L : usage.getUsed())
                .addPoolCommitted(usage == null ? 0L : usage.getCommitted());
        }

        final long[] metrics = new long[metricNames.size()];
        platform.sampleServerMetrics(metrics);
        for (final long metric : metrics) {
            sample.addPlatformMetrics(metric);
        }

        part.addSamples(sample);
        lastAllocated = allocated;
        lastGcCount = gcCount;
        lastGcTime = gcTime;
    }

    @Override
    public Server write(final ModuleContext context, final Part _part) {
        if (_part.first()) {
            part.addAllPlatformMetricNames(metricNames);
            for (final MemoryPoolMXBean pool : pools) {
                part.addMemoryPoolNames(pool.getName());
            }
        }

        final Server out = part.build();
        part = Server.newBuilder();
        return out;
    }

    // note: reports -1 when the jvm cant tell
    private long allocated() {
        return threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled()
            ? threads.getTotalThreadAllocatedBytes()
            : -1L;
    }

    // note: a collector reports -1 when it cant tell, count it as 0
    private long collectors(final ToLongFunction<GarbageCollectorMXBean> value) {
        long total = 0L;
        for (final GarbageCollectorMXBean collector : collectors) {
            total += Math.max(0L, value.applyAsLong(collector));
        }

        return total;
    }
}

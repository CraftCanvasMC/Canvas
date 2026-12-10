package io.canvasmc.amethyst.monitor;

import com.sun.management.GarbageCollectionNotificationInfo;
import com.sun.management.GcInfo;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.proto.Gc;
import io.canvasmc.amethyst.proto.GcEvent;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.management.ListenerNotFoundException;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import org.jspecify.annotations.Nullable;

public final class GcModule implements ProfilerModule, NotificationListener {
    public static final String ID = "gc";

    private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
    private final Set<String> heapPools = ManagementFactory.getMemoryPoolMXBeans().stream()
        .filter((pool) -> pool.getType() == MemoryType.HEAP)
        .map(MemoryPoolMXBean::getName)
        .collect(Collectors.toUnmodifiableSet());
    private final long jvmStartMillis = ManagementFactory.getRuntimeMXBean().getStartTime();

    private Gc.Builder part = Gc.newBuilder();
    private long profileStartMicros;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void start(final ModuleContext context) {
        // gc times are ms since jvm start, the profile counts micros since the profile start
        profileStartMicros = context.clock().startEpochNanos() / 1_000L;

        boolean listening = false;
        for (final GarbageCollectorMXBean collector : collectors) {
            if (collector instanceof NotificationEmitter emitter) {
                emitter.addNotificationListener(this, null, null);
                listening = true;
            }
        }

        if (!listening) {
            context.warn("The JVM collectors dont report collections, the gc section is empty");
        }
    }

    @Override
    public void stop(final ModuleContext context) {
        close(context);
    }

    @Override
    public synchronized Gc write(final ModuleContext context, final Part part) {
        final Gc out = this.part.build();
        this.part = Gc.newBuilder();
        return out;
    }

    @Override
    public void close(final ModuleContext context) {
        for (final GarbageCollectorMXBean collector : collectors) {
            if (collector instanceof NotificationEmitter emitter) {
                try {
                    emitter.removeNotificationListener(this);
                } catch (final ListenerNotFoundException ignored) {
                    // already gone?
                }
            }
        }
    }

    @Override
    public void handleNotification(
        final Notification notification,
        @Nullable
        final Object handback
    ) {
        if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(notification.getType())) {
            return;
        }

        final CompositeData data = (CompositeData) notification.getUserData();
        final GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from(data);
        final GcInfo cycle = info.getGcInfo();
        final Map<String, MemoryUsage> before = cycle.getMemoryUsageBeforeGc();
        final Map<String, MemoryUsage> after = cycle.getMemoryUsageAfterGc();
        final GcEvent.Builder event = GcEvent.newBuilder();

        long heapBefore = 0L;
        long heapAfter = 0L;
        for (final Map.Entry<String, MemoryUsage> pool : before.entrySet()) {
            final long used = pool.getValue().getUsed();
            final MemoryUsage afterUsage = after.get(pool.getKey());
            final long usedAfter = afterUsage == null ? used : afterUsage.getUsed();
            if (heapPools.contains(pool.getKey())) {
                heapBefore += used;
                heapAfter += usedAfter;
            }

            event.addPools(GcEvent.Pool.newBuilder().setName(pool.getKey()).setBefore(used).setAfter(usedAfter));
        }

        // ms precision is all the JVM gives us
        event.setId(cycle.getId())
            .setStartMicros((jvmStartMillis + cycle.getStartTime()) * 1_000L - profileStartMicros)
            .setDurationMicros(cycle.getDuration() * 1_000L)
            .setName(info.getGcName())
            .setAction(info.getGcAction())
            .setCause(info.getGcCause())
            .setHeapBefore(heapBefore)
            .setHeapAfter(heapAfter);

        synchronized (this) {
            part.addEvents(event);
        }
    }
}

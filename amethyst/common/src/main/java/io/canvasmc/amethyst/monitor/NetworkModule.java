package io.canvasmc.amethyst.monitor;

import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.hooks.HookSession;
import io.canvasmc.amethyst.hooks.ProfilerHooks;
import io.canvasmc.amethyst.module.ModuleContext;
import io.canvasmc.amethyst.module.Part;
import io.canvasmc.amethyst.module.ProfilerModule;
import io.canvasmc.amethyst.proto.Network;
import io.canvasmc.amethyst.proto.NetworkSample;
import io.canvasmc.amethyst.proto.PacketType;
import it.unimi.dsi.fastutil.ints.Int2LongAVLTreeMap;
import it.unimi.dsi.fastutil.ints.Int2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectSortedMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.jspecify.annotations.Nullable;

/**
 * Network traffic per region
 *
 * @param <C>
 *     the platform connection type
 * @param <P>
 *     the platform packet type
 */
public final class NetworkModule<C, P> implements ProfilerModule {
    public static final String ID = "network";
    public static final long NO_HANDLE = -1L;

    private final NetworkPlatform<C, P> platform;

    private final Map<Class<?>, Integer> inbound = new ConcurrentHashMap<>();
    private final Map<Class<?>, Integer> outbound = new ConcurrentHashMap<>();
    private final List<PacketType> typeTable = new ObjectArrayList<>();
    private final ConcurrentLinkedQueue<ConnectionTraffic<C>> connections = new ConcurrentLinkedQueue<>();


    private Network.Builder part = Network.newBuilder();
    private int writtenTypes;

    public NetworkModule(final NetworkPlatform<C, P> platform) {
        this.platform = platform;
    }

    public static NetworkModule<?, ?> create(final PlatformImplementation platform) {
        return new NetworkModule<>(platform.network());
    }

    /**
     * The network module of the running profile, null when nothing is profiling or the profiler left it out
     *
     * @param <C>
     *     the platform connection type, the one its {@link PlatformImplementation#network()} reads
     * @param <P>
     *     the platform packet type
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <C, P> NetworkModule<C, P> active() {
        final HookSession session = ProfilerHooks.active();
        return session == null ? null : (NetworkModule<C, P>) session.network();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void sample(final ModuleContext context, final long nanoTime) {
        final long timeMicros = context.clock().sinceStartMicros(nanoTime);
        final Long2ObjectSortedMap<Row> rows = new Long2ObjectAVLTreeMap<>();
        for (final Iterator<ConnectionTraffic<C>> iterator = connections.iterator(); iterator.hasNext(); ) {
            final ConnectionTraffic<C> traffic = iterator.next();
            final boolean closed = traffic.closed;
            if (!closed) {
                traffic.lastHandle = platform.connectionHandle(traffic.connection);
            }

            final long handle = traffic.lastHandle;
            if (!context.keeps(handle)) {
                // TODO - add a reset func instead of just adding to an empty row
                traffic.drainInto(new Row());
            }
            else {
                final Row row = rows.computeIfAbsent(handle, (_) -> new Row());
                traffic.drainInto(row);
                if (!closed) {
                    row.connections++;
                }
            }

            if (closed) {
                iterator.remove();
            }
        }

        for (final Long2ObjectMap.Entry<Row> entry : rows.long2ObjectEntrySet()) {
            final Row row = entry.getValue();
            final NetworkSample.Builder sample = NetworkSample.newBuilder()
                .setTimeMicros(timeMicros)
                .setHandle(entry.getLongKey())
                .setBytesIn(row.bytesIn)
                .setBytesOut(row.bytesOut)
                .setPacketsIn(row.packetsIn)
                .setPacketsOut(row.packetsOut)
                .setConnections(row.connections);
            for (final Int2LongMap.Entry type : row.types.int2LongEntrySet()) {
                sample.addType(type.getIntKey()).addTypeCount(type.getLongValue());
            }

            part.addSamples(sample);
        }
    }

    @Override
    public Network write(final ModuleContext context, final Part part) {
        // only the types new since the previous part, their index is their place in the table
        synchronized (typeTable) {
            this.part.addAllPacketTypes(typeTable.subList(writtenTypes, typeTable.size()));
            writtenTypes = typeTable.size();
        }

        final Network out = this.part.build();
        this.part = Network.newBuilder();
        return out;
    }

    @Override
    public void close(final ModuleContext context) {
        connections.clear();
    }

    public ConnectionTraffic<C> traffic(
        final C connection,
        @Nullable
        final ConnectionTraffic<C> cached
    ) {
        if (cached != null && cached.owner == this && cached.connection == connection) {
            return cached;
        }

        final ConnectionTraffic<C> created = new ConnectionTraffic<>(this, connection);
        connections.add(created);
        return created;
    }

    public void packet(final ConnectionTraffic<C> traffic, final P packet, final boolean in) {
        traffic.packet(type(packet, in), in);
    }

    private int type(final P packet, final boolean in) {
        final Map<Class<?>, Integer> types = in ? inbound : outbound;
        final Integer known = types.get(packet.getClass());
        if (known != null) {
            return known;
        }

        return types.computeIfAbsent(
            packet.getClass(), (_) -> {
                final PacketType described = PacketType.newBuilder()
                    .setName(platform.describePacket(packet))
                    .setDirection(in ? PacketType.Direction.DIRECTION_INBOUND : PacketType.Direction.DIRECTION_OUTBOUND)
                    .build();
                synchronized (typeTable) {
                    typeTable.add(described);
                    return typeTable.size() - 1;
                }
            }
        );
    }

    public static final class Row {
        // note: must be sorted so rows are stable
        final Int2LongAVLTreeMap types = new Int2LongAVLTreeMap();

        long bytesIn;
        long bytesOut;
        long packetsIn;
        long packetsOut;
        int connections;
    }
}

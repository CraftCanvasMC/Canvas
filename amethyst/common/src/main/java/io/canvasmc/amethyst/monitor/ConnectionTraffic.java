package io.canvasmc.amethyst.monitor;

import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

public final class ConnectionTraffic<C> {
    static final int MAX_TYPES = 512;

    final NetworkModule<C, ?> owner;
    final C connection;

    private final AtomicLongArray types = new AtomicLongArray(MAX_TYPES);
    private final LongAdder bytesIn = new LongAdder();
    private final LongAdder bytesOut = new LongAdder();
    private final LongAdder packetsIn = new LongAdder();
    private final LongAdder packetsOut = new LongAdder();

    // the region the connection was in at the last interval, a closed one keeps it for its final counts
    public long lastHandle = NetworkModule.NO_HANDLE;
    public volatile boolean closed;

    ConnectionTraffic(final NetworkModule<C, ?> owner, final C connection) {
        this.owner = owner;
        this.connection = connection;
    }

    void packet(final int type, final boolean in) {
        (in ? packetsIn : packetsOut).increment();
        if (type < MAX_TYPES) {
            types.incrementAndGet(type);
        }
    }

    public void bytes(final long bytes, final boolean in) {
        (in ? bytesIn : bytesOut).add(bytes);
    }

    public void close() {
        closed = true;
    }

    /// Adds the counts since the previous drain to the row and resets them
    public void drainInto(final NetworkModule.Row row) {
        row.bytesIn += bytesIn.sumThenReset();
        row.bytesOut += bytesOut.sumThenReset();
        row.packetsIn += packetsIn.sumThenReset();
        row.packetsOut += packetsOut.sumThenReset();
        for (int type = 0; type < MAX_TYPES; type++) {
            if (types.get(type) != 0L) {
                row.types.addTo(type, types.getAndSet(type, 0L));
            }
        }
    }

    public void resetCounts() {
        bytesIn.reset();
        bytesOut.reset();
        packetsIn.reset();
        packetsOut.reset();
        for (int type = 0; type < MAX_TYPES; type++) {
            types.getAndSet(type, 0L);
        }
    }
}

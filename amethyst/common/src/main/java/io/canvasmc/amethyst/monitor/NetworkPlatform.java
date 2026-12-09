package io.canvasmc.amethyst.monitor;

/**
 * How the platform connections and packets look to the {@link NetworkModule}
 *
 * @param <C>
 *     the platform connection type
 * @param <P>
 *     the platform packet type
 */
public interface NetworkPlatform<C, P> {
    NetworkPlatform<?, ?> NONE = (_) -> NetworkModule.NO_HANDLE;

    /**
     * Which region a connection belongs to, called on the profiler thread every metric interval, so it must NEVER touch
     * the connections player state beyond reading where it is
     *
     * @return the handle of the region owning the connections player, or
     *     {@link io.canvasmc.amethyst.monitor.NetworkModule#NO_HANDLE} when it isn't owned by anything(login?)
     */
    long connectionHandle(final C connection);

    /// The name of a packet type in reports, called once per packet class and direction
    default String describePacket(final P packet) {
        return packet.getClass().getSimpleName();
    }
}

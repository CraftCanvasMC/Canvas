package io.canvasmc.canvas.event;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/**
 * Called when an entity is about to be teleported from one location to another.
 * <br>
 * This may be as a result of natural causes (Enderman, Shulker), pathfinding (Wolf), or commands (/teleport).
 * <br>
 * This <b>*can*</b> be a player!
 *
 * @apiNote Modification of the "to" location is not allowed as of 26.4.1+ due to a multitude of risks. To modify the
 *          destination location, cancel the event and teleport the entity via their scheduler to the desired location.
 */
public class EntityTeleportAsyncEvent extends EntityEvent implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final Location from;
    private final PlayerTeleportEvent.TeleportCause cause;
    private final Location to;
    private boolean cancelled;

    @ApiStatus.Internal
    public EntityTeleportAsyncEvent(
        final Entity entity,
        final Location from,
        @Nullable
        final Location to,
        final PlayerTeleportEvent.TeleportCause cause
    ) {
        super(entity);
        this.from = from;
        this.to = (to != null) ? to : from;
        this.cause = cause;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    /**
     * Gets the location that this entity moved from
     *
     * @return a copy of the location this entity moved from
     */
    public Location getFrom() {
        return this.from.clone();
    }

    /**
     * Gets the location that this entity moved to
     *
     * @return a copy of the location the entity moved to; changing it has no effect
     */
    public Location getTo() {
        return this.to.clone();
    }

    /**
     * Gets the cause of the entity teleport
     *
     * @return the teleport cause
     */
    public PlayerTeleportEvent.TeleportCause getCause() {
        return cause;
    }

    @Override
    public boolean isCancelled() {
        return this.cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLER_LIST;
    }

    /**
     * The type of teleport being called
     */
    public enum TeleportType {
        /**
         * The teleport origin and destination is in the same region, calling a sync teleport
         *
         * @apiNote The teleport will be completed on the same tick it started on the same thread, since it's a sync
         *     teleport
         */
        SAME_REGION,
        /**
         * The teleport origin and destination are in different regions, but the same world, calling an async teleport
         */
        CROSS_REGION,
        /**
         * The teleport origin and destination are in different worlds
         */
        CROSS_WORLD
    }
}

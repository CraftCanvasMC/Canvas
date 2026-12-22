package io.canvasmc.canvas.event;

import java.util.Random;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

public class EntityRandomTeleportAsyncEvent extends EntityEvent implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final PlayerTeleportEvent.TeleportCause cause;
    private final Location origin;

    @Nullable
    private PositionGenerator generator;
    private boolean cancelled;

    @ApiStatus.Internal
    public EntityRandomTeleportAsyncEvent(
        final Entity entity,
        final Location origin,
        final PlayerTeleportEvent.TeleportCause cause
    ) {
        super(entity);
        this.origin = origin.clone();
        this.cause = cause;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    /**
     * Gets the origin the random positions are generated from.
     *
     * @return a copy of the origin
     */
    public Location getOrigin() {
        return this.origin.clone();
    }

    /**
     * Gets the generator used to create a candidate position for each attempt.
     *
     * @return the position generator
     */
    @Nullable
    public PositionGenerator getGenerator() {
        return this.generator;
    }

    /**
     * Sets the generator used to create a candidate position for each attempt.
     *
     * @param generator the new position generator
     */
    public void setGenerator(final @Nullable PositionGenerator generator) {
        this.generator = generator;
    }

    /**
     * Gets the cause of the random teleport.
     *
     * @return the teleport cause
     */
    public PlayerTeleportEvent.TeleportCause getCause() {
        return this.cause;
    }

    @Override
    public boolean isCancelled() {
        return this.cancelled;
    }

    @Override
    public void setCancelled(final boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLER_LIST;
    }

    /**
     * Creates a candidate position for one random teleport attempt.
     */
    @FunctionalInterface
    public interface PositionGenerator {

        /**
         * @param random  the random to use
         * @param originX origin X
         * @param originY origin Y
         * @param originZ origin Z
         * @return the candidate position. It's clamped to the world border, then to the entity region. A Y below the
         *         world fails the attempt. A Y above the world starts the floor search at the top of the world.
         */
        Vector generate(final Random random, final double originX, final double originY, final double originZ);
    }
}

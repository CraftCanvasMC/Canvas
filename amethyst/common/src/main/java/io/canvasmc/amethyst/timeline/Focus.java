package io.canvasmc.amethyst.timeline;

/**
 * What a focused profile follows instead of every handle
 *
 * @author dueris
 */
public sealed interface Focus permits FocusArea, Focus.GlobalTick {
    Focus GLOBAL_TICK = new GlobalTick();

    long handle();

    record GlobalTick() implements Focus {
        @Override
        public long handle() {
            return 0L;
        }
    }
}

package io.canvasmc.amethyst.module;

import org.jetbrains.annotations.Range;

/**
 * A part of a profile. Long profiles are written in parts so memory doesnt constantly climb
 *
 * @param index
 *     0 for the first part
 * @param fromNano
 *     the nanos the part started at, the end of the previous one
 * @param toNano
 *     the nanos the part ended at
 * @param last
 *     the profile stopped, this is the final part
 *
 * @author dueris
 */
public record Part(
    @Range(from = 0, to = Integer.MAX_VALUE)
    int index,
    long fromNano,
    long toNano,
    boolean last
) {
    public boolean first() {
        return index == 0;
    }
}

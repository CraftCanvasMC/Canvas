package io.canvasmc.amethyst.timeline;

/**
 * Region lifecycle events from the platform regionizer, called on whatever thread the regionizer does the change on
 *
 * @author dueris
 */
public interface RegionListener {

    void created(final String world, final long handle, final long[] sections);

    void destroyed(final String world, final long handle);

    void active(final String world, final long handle);

    void inactive(final String world, final long handle);

    void merged(final String world, final long from, final long into, final long[] survivorSections);

    void split(final String world, final long from, final long[] into);
}

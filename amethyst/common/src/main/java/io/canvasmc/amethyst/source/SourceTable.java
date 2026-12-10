package io.canvasmc.amethyst.source;

import io.canvasmc.amethyst.AmethystUtils;
import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.proto.Samples;
import io.canvasmc.amethyst.table.IndexTable;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.regex.Pattern;

/**
 * The source of every class, cached. Index 0 is always the server itself
 *
 * @author dueris
 */
public final class SourceTable {

    // lambdas and hidden classes can't be looked up by name, their host class can
    private static final Pattern GENERATED_SUFFIX = Pattern.compile("\\$\\$Lambda.*|\\.0x.*");

    private final SourceResolver resolver;
    private final SourceInfo internals;
    private final IndexTable<SourceInfo> sources = new IndexTable<>();
    private final Object2IntOpenHashMap<String> byClass = new Object2IntOpenHashMap<>();

    public SourceTable(final PlatformImplementation platform) {
        this.resolver = platform.sources();
        this.internals = SourceInfo.internals(platform);
        this.byClass.defaultReturnValue(-1);

        // add the internal source ourselves, since we cant guarantee the platform will remember
        sources.add(internals);

        try {
            // add all platform sources
            resolver.known().forEach(sources::add);
        } catch (final Throwable thrown) {
            // works without them, they just aren't listed until sampled :rgb_shrug:
            AmethystUtils.LOGGER.debug("The platform couldn't list its sources", thrown);
        }
    }

    public int of(final String className) {
        final String host = GENERATED_SUFFIX.matcher(className).replaceFirst("");
        final int cached = byClass.getInt(host);
        if (cached != -1) {
            return cached;
        }

        // try and identify the source, if we cant do it, just assume internals
        SourceInfo source;
        try {
            source = resolver.identify(host);
        } catch (final RuntimeException | LinkageError thrown) {
            // cached below, so this logs once per class
            AmethystUtils.LOGGER.debug("The platform couldn't identify {}", host, thrown);
            source = null;
        }

        final int index = sources.add(source == null ? internals : source);
        byClass.put(host, index);
        return index;
    }

    public void write(final Samples.Builder out) {
        for (final SourceInfo source : sources.unwritten()) {
            out.addSources(source.toProto());
        }
    }
}

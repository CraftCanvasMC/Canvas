package io.canvasmc.amethyst.module;

import io.canvasmc.amethyst.PlatformImplementation;
import io.canvasmc.amethyst.environment.ConfigModule;
import io.canvasmc.amethyst.environment.SystemModule;
import io.canvasmc.amethyst.monitor.GcModule;
import io.canvasmc.amethyst.monitor.NetworkModule;
import io.canvasmc.amethyst.monitor.ServerModule;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.SequencedMap;
import org.jetbrains.annotations.Unmodifiable;

public final class ModuleRegistry {
    private static final SequencedMap<String, ModuleFactory> FACTORIES = new LinkedHashMap<>();

    static {
        FACTORIES.put(ServerModule.ID, ServerModule::new);
        FACTORIES.put(NetworkModule.ID, NetworkModule::create);
        FACTORIES.put(GcModule.ID, (_) -> new GcModule());
        FACTORIES.put(SystemModule.ID, SystemModule::new);
        FACTORIES.put(ConfigModule.ID, ConfigModule::new);
    }

    private ModuleRegistry() {
    }

    @Unmodifiable
    public static List<String> ids() {
        return List.copyOf(FACTORIES.keySet());
    }

    /**
     * Makes the modules of a new profile
     *
     * @param without
     *     ids to leave out, any case
     *
     * @throws IllegalArgumentException
     *     naming an id that doesn't exist, with the ones that do
     */
    @Unmodifiable
    public static List<ProfilerModule> create(final PlatformImplementation platform, final Collection<String> without) {
        final List<String> left = new ObjectArrayList<>();
        for (final String id : without) {
            final String lower = id.toLowerCase(Locale.ROOT);
            if (!FACTORIES.containsKey(lower)) {
                throw new IllegalArgumentException("Unknown module \"" + id + "\", the modules are " + String.join(
                    ", ",
                    FACTORIES.keySet()
                ));
            }

            left.add(lower);
        }

        final List<ProfilerModule> out = new ObjectArrayList<>();
        FACTORIES.forEach((id, factory) -> {
            if (!left.contains(id)) {
                out.add(factory.create(platform));
            }
        });

        return out;
    }
}

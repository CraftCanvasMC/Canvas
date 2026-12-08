package io.canvasmc.canvas.subcommands;

import com.google.common.base.Strings;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.canvasmc.canvas.commands.SubCommand;
import io.canvasmc.canvas.threadedregions.ScheduledHandleTickState;
import io.papermc.paper.threadedregions.RegionizedServer;
import io.papermc.paper.threadedregions.ThreadedRegionizer;
import io.papermc.paper.threadedregions.TickRegionScheduler;
import io.papermc.paper.threadedregions.TickRegions;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;
import static net.minecraft.commands.suggestions.SuggestionContext.matchesSubStr;

public class RegionTickSubCommand implements SubCommand {
    private static final SimpleCommandExceptionType TOO_MANY_ARGUMENTS = new SimpleCommandExceptionType(
        Component.literal("Too many arguments provided for handle definition")
    );
    private static final SimpleCommandExceptionType UNKNOWN_ARGUMENTS = new SimpleCommandExceptionType(
        Component.literal("Unknown argument(s) provided for handle definition")
    );
    private static final SimpleCommandExceptionType MUST_BE_PLAYER = new SimpleCommandExceptionType(
        Component.literal("You must be a player to execute with local arguments")
    );
    private static final SimpleCommandExceptionType NO_REGION_EXISTS = new SimpleCommandExceptionType(
        Component.literal("No region exists at the specified block coordinates")
    );
    private static final ArgumentType<Float> RATE = FloatArgument.floatArg(
        TickRegionScheduler.MIN_TR,
        TickRegionScheduler.MAX_TR
    );

    @Override
    public String getDescription() {
        return "Allows modifying the server-wide, or schedule handle specific tick states";
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> construct(
        final LiteralArgumentBuilder<CommandSourceStack> base,
        final CommandBuildContext buildContext
    ) {
        return base
            .then(literal("rate")
                      .then(argument("rate", RATE)
                                .executes(RegionTickSubCommand::rate)))
            // capped at 100k ticks, because yes... people do this... and it causes issues
            .then(literal("sprint")
                      .then(argument("ticks", LongArgument.longArg(0L, 100_000L))
                                .then(argument("handle", StringArgument.greedyString())
                                          .suggests(new HandleSuggestionProvider())
                                          .executes(RegionTickSubCommand::sprint))))
            .then(literal("walk")
                      .then(argument("handle", StringArgument.greedyString())
                                .suggests(new HandleSuggestionProvider())
                                .executes(RegionTickSubCommand::walk)))
            .then(literal("pause")
                      .then(argument("handle", StringArgument.greedyString())
                                .suggests(new HandleSuggestionProvider())
                                .executes(RegionTickSubCommand::pause)))
            .then(literal("play")
                      .then(argument("handle", StringArgument.greedyString())
                                .suggests(new HandleSuggestionProvider())
                                .executes(RegionTickSubCommand::play)));
    }

    @Override
    public String getName() {
        return "tick";
    }

    private static int rate(final CommandContext<CommandSourceStack> context) {
        TickRegionScheduler.setTickRate(FloatArgument.getFloat(context, "rate"));
        return Command.SINGLE_SUCCESS;
    }

    private static int sprint(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        final long ticksToSprint = LongArgument.getLong(context, "ticks");

        postActionTo(
            StringArgument.getString(context, "handle"),
            context.getSource().getPlayer(),
            (scheduleHandle) -> scheduleHandle.getTickManager()
                .postAction(new ScheduledHandleTickState.Action.StartSprinting(ticksToSprint))
        );

        context.getSource().sendSuccess(
            () -> Component.literal("Posted to marked schedule handles to sprint for " + ticksToSprint + " ticks"),
            true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int walk(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        postActionTo(
            StringArgument.getString(context, "handle"),
            context.getSource().getPlayer(),
            (scheduleHandle) -> {
                if (scheduleHandle.getTickManager().isSprinting()) {
                    scheduleHandle.getTickManager().postAction(new ScheduledHandleTickState.Action.StopSprinting());
                }
            }
        );

        context.getSource().sendSuccess(
            () -> Component.literal("Posted to marked schedule handles to stop sprinting"),
            true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int pause(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        postActionTo(
            StringArgument.getString(context, "handle"),
            context.getSource().getPlayer(),
            (scheduleHandle) -> scheduleHandle.getTickManager().postAction(new ScheduledHandleTickState.Action.Pause())
        );

        context.getSource().sendSuccess(
            () -> Component.literal("Posted to marked schedule handles to pause running game elements"),
            true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int play(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        postActionTo(
            StringArgument.getString(context, "handle"),
            context.getSource().getPlayer(),
            (scheduleHandle) -> scheduleHandle.getTickManager().postAction(new ScheduledHandleTickState.Action.Play())
        );

        context.getSource().sendSuccess(
            () -> Component.literal("Posted to marked schedule handles to run game elements"),
            true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static void postActionTo(
        final String arg,
        @Nullable
        final ServerPlayer entityPlayer,
        final Consumer<TickRegionScheduler.RegionScheduleHandle> action
    ) throws CommandSyntaxException {
        final String[] parts = arg.split("\\s+");
        if (parts.length == 0) {
            throw UNKNOWN_ARGUMENTS.create();
        }

        final String first = parts[0].toLowerCase(Locale.ROOT);
        switch (first) {
            case "global" -> action.accept(RegionizedServer.getGlobalTickData());
            case "server" -> {
                action.accept(RegionizedServer.getGlobalTickData());
                for (final ServerLevel level : MinecraftServer.getServer().getAllLevels()) {
                    level.regioniser.computeForAllRegionsUnsynchronised(
                        (region) -> action.accept(region.getData().tickHandle)
                    );
                }
            }
            default -> {
                if (parts.length > 2) {
                    throw TOO_MANY_ARGUMENTS.create();
                }

                if (parts.length != 2) {
                    throw UNKNOWN_ARGUMENTS.create();
                }

                if (entityPlayer == null) {
                    throw MUST_BE_PLAYER.create();
                }

                final String second = parts[1];
                final int chunkX = (first.equals("~") ? entityPlayer.getBlockX() : Integer.parseInt(first)) >> 4;
                final int chunkZ = (second.equals("~") ? entityPlayer.getBlockZ() : Integer.parseInt(second)) >> 4;
                final ThreadedRegionizer.ThreadedRegion<TickRegions.TickRegionData, TickRegions.TickRegionSectionData>
                    region = entityPlayer.level().regioniser.getRegionAtUnsynchronised(chunkX, chunkZ);
                if (region == null) {
                    throw NO_REGION_EXISTS.create();
                }

                action.accept(region.getData().tickHandle);
            }
        }
    }

    private static final class HandleSuggestionProvider implements SuggestionProvider<CommandSourceStack> {
        public static final SimpleCommandExceptionType ERROR_NOT_COMPLETE = new SimpleCommandExceptionType(
            Component.translatable("argument.pos2d.incomplete")
        );

        @Contract(pure = true)
        @Override
        public CompletableFuture<Suggestions> getSuggestions(
            final CommandContext<CommandSourceStack> context,
            final SuggestionsBuilder builder
        ) {
            final String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
            for (final String id : List.of("global", "server")) {
                if (remaining.isEmpty() || matchesSubStr(remaining, id)) {
                    builder.suggest(id);
                }
            }

            // the server has no look-at target since 26.4, so its always the global default
            final SuggestionContext.TextCoordinates coordinates = !remaining.isEmpty() && remaining.charAt(0) == '^'
                ? SuggestionContext.TextCoordinates.DEFAULT_LOCAL
                : SuggestionContext.TextCoordinates.DEFAULT_GLOBAL;
            return SuggestionContext.suggest(gatherCoordinates(remaining, List.of(coordinates)), builder);
        }

        private List<String> gatherCoordinates(
            final String remaining,
            final Collection<SuggestionContext.TextCoordinates> coordinates
        ) {
            final Predicate<String> validator = Commands.createValidator(this::parse);
            final List<String> list = new ObjectArrayList<>();
            if (Strings.isNullOrEmpty(remaining)) {
                for (final SuggestionContext.TextCoordinates textCoordinates : coordinates) {
                    final String xz = textCoordinates.x() + " " + textCoordinates.z();
                    if (validator.test(xz)) {
                        list.add(textCoordinates.x());
                        list.add(xz);
                    }
                }

                return list;
            }

            final String[] parts = remaining.split(" ");
            if (parts.length == 1) {
                for (final SuggestionContext.TextCoordinates textCoordinates : coordinates) {
                    final String xz = parts[0] + " " + textCoordinates.z();
                    if (validator.test(xz)) {
                        list.add(xz);
                    }
                }
            }

            return list;
        }

        public void parse(final StringReader reader) throws CommandSyntaxException {
            final int cursor = reader.getCursor();
            if (!reader.canRead()) {
                throw ERROR_NOT_COMPLETE.createWithContext(reader);
            }

            final WorldCoordinate x = WorldCoordinate.parseInt(reader);
            if (!reader.canRead() || reader.peek() != ' ') {
                reader.setCursor(cursor);
                throw ERROR_NOT_COMPLETE.createWithContext(reader);
            }

            reader.skip();
            final WorldCoordinate z = WorldCoordinate.parseInt(reader);
            // only validates, the result isnt used
            new WorldCoordinates(x, new WorldCoordinate(true, 0.0), z);
        }
    }
}

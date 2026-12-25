package io.canvasmc.canvas.subcommands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.canvasmc.canvas.GlobalConfiguration;
import io.canvasmc.canvas.commands.SubCommand;
import io.papermc.paper.threadedregions.RegionizedServer;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.server.MinecraftServer;

import static net.minecraft.commands.Commands.argument;

public class SetMaxPlayersSubCommand implements SubCommand {

    @Override
    public String getDescription() {
        return "Sets the maximum number of players allowed on this server.";
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> construct(
        final LiteralArgumentBuilder<CommandSourceStack> base,
        final CommandBuildContext buildContext
    ) {
        return base.then(argument("count", IntegerArgument.integer(0))
                             .executes((context) -> execute(IntegerArgument.getInteger(context, "count"))));
    }

    @Override
    public String getName() {
        return "setmaxplayers";
    }

    private static int execute(final int newSize) {
        RegionizedServer.getInstance().scheduleToOrExecute(() -> {
            // vanilla saves max-players to server properties itself since 26.4
            MinecraftServer.getServer().server.setMaxPlayers(newSize);
            GlobalConfiguration.broadcast("Set max player count to " + newSize, GlobalConfiguration.INFO);
        });
        return Command.SINGLE_SUCCESS;
    }
}

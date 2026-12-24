package com.fundamentum.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import java.lang.reflect.Field;
import net.minecraft.commands.CommandBox;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.ServerPlayerSuggestionContext;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The server's command tree for the self tests: 26.4.1 keeps one tree to parse with and one to suggest with, both closed. */
public final class ServerCommands {
    private ServerCommands() { }

    /** Runs a command and returns its result, or throws what is wrong with it. */
    public static int run(MinecraftServer server, String command, CommandSourceStack source) throws CommandSyntaxException {
        return parse(server, command, source).unpack().executeAll(source, (context, success, result) -> { });
    }

    public static ParseBox.Result parse(MinecraftServer server, String command, CommandSourceStack source) {
        return server.getCommands().parseBox().parse(command, ParseContext.of(source));
    }

    public static CommandNode<ParseContext> root(MinecraftServer server) {
        return ServerCommands.<ParseContext>tree(server.getCommands().parseBox()).getRoot();
    }

    /** Whether a player is shown the command and can run it. */
    public static boolean usable(MinecraftServer server, ServerPlayer player, String command) {
        CommandNode<ParseContext> run = root(server).getChild(command);
        CommandNode<SuggestionContext> shown = ServerCommands.<SuggestionContext>tree(server.getCommands().suggestionBox()).getRoot().getChild(command);
        if (run == null || shown == null) return false;
        boolean canRun = run.canUse(ParseContext.of(player));
        if (canRun != shown.canUse(new ServerPlayerSuggestionContext(player))) {
            throw new IllegalStateException("/" + command + " is shown and refused, or hidden and run");
        }
        return canRun;
    }

    @SuppressWarnings("unchecked")
    private static <C extends ParseContext> CommandDispatcher<C> tree(CommandBox<C> box) {
        try {
            Field f = CommandBox.class.getDeclaredField("dispatcher");
            f.setAccessible(true);
            return (CommandDispatcher<C>) f.get(box);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}

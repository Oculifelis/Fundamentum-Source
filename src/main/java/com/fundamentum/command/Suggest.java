package com.fundamentum.command;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.level.ServerPlayer;

/**
 * Command suggestions the server works out. 26.4.1 only takes its own kind of suggestion in a command tree (a plain
 * lambda throws while the tree is built), and asks it with a {@link SuggestionContext}, not a command source.
 */
public final class Suggest {
    private Suggest() { }

    /** What to suggest, from the command so far. */
    @FunctionalInterface
    public interface Source {
        CompletableFuture<Suggestions> get(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) throws CommandSyntaxException;
    }

    public static SuggestionProvider<CommandSourceStack> of(Source source) {
        ServerOnlyCustomSuggestion suggestion = (server, context, builder) -> source.get(context, builder);
        return suggestion.toBrigadier();
    }

    /** The player typing, or null. */
    public static ServerPlayer player(CommandContext<? extends SuggestionContext> context) {
        return context.getSource().entity() instanceof ServerPlayer p ? p : null;
    }
}

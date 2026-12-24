package com.fundamentum.port;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.server.permission.handler.NeoPermissionProviderCheck;

/**
 * Commands with the same calls on every version: where to add them, the operator check and the id argument (whose
 * class and permission check were renamed between versions). Register listeners while the mod is constructed.
 *
 * <pre>{@code FCommands.listen(d -> d.register(Commands.literal("fundamentum").requires(FCommands.op())
 *     .then(Commands.literal("thing").then(Commands.argument("id", FCommands.id()).executes(c -> run(FCommands.getId(c, "id")))))));}</pre>
 */
public final class FCommands {
    private FCommands() { }

    private static final List<Consumer<CommandDispatcher<CommandSourceStack>>> LISTENERS = new ArrayList<>();
    private static boolean hooked;

    /** Runs every time the server builds its command tree (start and reload). */
    public static synchronized void listen(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        LISTENERS.add(listener);
        if (!hooked) {
            hooked = true;
            NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> LISTENERS.forEach(l -> l.accept(e.getDispatcher())));
        }
    }

    /** Operator permission (level 2, the level of /gamemode). */
    public static Predicate<CommandSourceStack> op() {
        return Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS);
    }

    /**
     * For {@code requires}: hides a command from players while an optional system is off (see {@link com.fundamentum.system.Systems}), so it does
     * not show up or run. Functions, command blocks and the console are let through, since functions are read before the
     * world's data says which systems are on.
     */
    public static Predicate<CommandSourceStack> system(String system) {
        // 26.4.1 takes no plain lambda in a command tree, and asks for the player's own list with a SuggestionContext
        return new NeoPermissionProviderCheck<>(s -> !player(s) || com.fundamentum.system.Systems.on(system));
    }

    private static boolean player(PermissionSetSupplier s) {
        if (s instanceof CommandSourceStack c) return c.getPlayer() != null;
        if (s instanceof ParseContext.Simple c) return c.player() != null;
        return s instanceof SuggestionContext c && c.entity() instanceof Player;
    }

    /** A namespaced id argument ({@code mymod:thing}). */
    public static ArgumentType<?> id() {
        return IdentifierArgument.id();
    }

    public static FId getId(CommandContext<CommandSourceStack> context, String name) {
        return FId.from(IdentifierArgument.getId(context, name));
    }
}

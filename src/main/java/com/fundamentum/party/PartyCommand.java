package com.fundamentum.party;

import com.fundamentum.port.FCommands;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /party invite <player>}, {@code accept [<player>]}, {@code deny [<player>]}, {@code leave},
 * {@code kick <name>}, {@code lead <name>}, {@code disband} and {@code list}. Open to every player.
 */
final class PartyCommand {
    private PartyCommand() { }

    /** Names of the caller's party members, online or not. */
    private static final SuggestionProvider<CommandSourceStack> MEMBERS = (c, b) -> {
        ServerPlayer p = c.getSource().getPlayer();
        Parties.Party party = p == null ? null : Parties.partyOf(p);
        if (party == null) return b.buildFuture();
        return SharedSuggestionProvider.suggest(party.members().stream().filter(u -> !u.equals(p.getUUID())).map(party::name), b);
    };

    static void init() {
        FCommands.listen(d -> d.register(Commands.literal("party").requires(FCommands.system(com.fundamentum.system.Systems.PARTIES))
            .then(Commands.literal("invite")
                .then(Commands.argument("player", EntityArgument.player()).executes(PartyCommand::invite)))
            .then(Commands.literal("accept").executes(c -> accept(c, false))
                .then(Commands.argument("player", EntityArgument.player()).executes(c -> accept(c, true))))
            .then(Commands.literal("deny").executes(c -> deny(c, false))
                .then(Commands.argument("player", EntityArgument.player()).executes(c -> deny(c, true))))
            .then(Commands.literal("leave").executes(c -> done(c, Parties.leave(c.getSource().getPlayerOrException()), "party.fundamentum.left")))
            .then(Commands.literal("kick")
                .then(Commands.argument("name", StringArgumentType.word()).suggests(MEMBERS).executes(PartyCommand::kick)))
            .then(Commands.literal("lead")
                .then(Commands.argument("name", StringArgumentType.word()).suggests(MEMBERS).executes(PartyCommand::lead)))
            .then(Commands.literal("disband").executes(c -> done(c, Parties.disband(c.getSource().getPlayerOrException()), "party.fundamentum.disbanded")))
            .then(Commands.literal("list").executes(PartyCommand::list))));
    }

    private static int done(CommandContext<CommandSourceStack> c, String failed, String okKey, Object... args) {
        if (failed != null) {
            c.getSource().sendFailure(Component.translatable(failed));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.translatable(okKey, args), false);
        return 1;
    }

    private static int invite(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer from = c.getSource().getPlayerOrException();
        ServerPlayer to = EntityArgument.getPlayer(c, "player");
        String failed = Parties.invite(from, to);
        if (failed == null) {
            String cmd = "/party accept " + from.getScoreboardName();
            MutableComponent accept = Component.translatable("party.fundamentum.accept_button").withStyle(s -> s
                .withColor(ChatFormatting.GREEN).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)));
            MutableComponent deny = Component.translatable("party.fundamentum.deny_button").withStyle(s -> s
                .withColor(ChatFormatting.RED).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/party deny " + from.getScoreboardName())));
            to.sendSystemMessage(Component.translatable("party.fundamentum.invited_you", from.getDisplayName(), PartyConfig.inviteSeconds.get())
                .append(" ").append(accept).append(" ").append(deny));
        }
        return done(c, failed, "party.fundamentum.invite_sent", to.getDisplayName());
    }

    private static int accept(CommandContext<CommandSourceStack> c, boolean named) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        UUID from = named ? EntityArgument.getPlayer(c, "player").getUUID() : null;
        String failed = Parties.accept(p, from);
        if (failed == null) tellParty(p, Component.translatable("party.fundamentum.joined", p.getDisplayName()));
        return failed == null ? 1 : done(c, failed, "");
    }

    private static int deny(CommandContext<CommandSourceStack> c, boolean named) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Parties.deny(p, named ? EntityArgument.getPlayer(c, "player").getUUID() : null);
        return done(c, null, "party.fundamentum.denied");
    }

    private static UUID member(Parties.Party party, String name) {
        for (UUID u : party.members()) if (party.name(u).equalsIgnoreCase(name)) return u;
        return null;
    }

    private static int kick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Parties.Party party = Parties.partyOf(p);
        String name = StringArgumentType.getString(c, "name");
        UUID target = party == null ? null : member(party, name);
        if (party != null && target == null) return done(c, "party.fundamentum.not_member", "");
        int r = done(c, Parties.kick(p, target), "party.fundamentum.kicked", name);
        if (r > 0) {
            ServerPlayer gone = Parties.serverOf(p).getPlayerList().getPlayer(target);
            if (gone != null) gone.sendSystemMessage(Component.translatable("party.fundamentum.you_were_kicked"));
        }
        return r;
    }

    private static int lead(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Parties.Party party = Parties.partyOf(p);
        String name = StringArgumentType.getString(c, "name");
        UUID target = party == null ? null : member(party, name);
        if (party != null && target == null) return done(c, "party.fundamentum.not_member", "");
        int r = done(c, Parties.lead(p, target), "party.fundamentum.new_leader", name);
        if (r > 0) tellParty(p, Component.translatable("party.fundamentum.new_leader", name));
        return r;
    }

    private static int list(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Parties.Party party = Parties.partyOf(p);
        if (party == null) return done(c, "party.fundamentum.none", "");
        MinecraftServer server = Parties.serverOf(p);
        MutableComponent out = Component.translatable("party.fundamentum.list", party.members().size(), PartyConfig.maxPartySize.get());
        for (UUID u : party.members()) {
            boolean online = server.getPlayerList().getPlayer(u) != null;
            MutableComponent line = Component.literal("\n " + party.name(u)).withStyle(online ? ChatFormatting.WHITE : ChatFormatting.GRAY);
            if (u.equals(party.leader())) line.append(Component.translatable("party.fundamentum.leader_mark").withStyle(ChatFormatting.GOLD));
            out.append(line);
        }
        c.getSource().sendSuccess(() -> out, false);
        return party.members().size();
    }

    private static void tellParty(ServerPlayer p, Component message) {
        Parties.Party party = Parties.partyOf(p);
        if (party == null) return;
        MinecraftServer server = Parties.serverOf(p);
        for (UUID u : party.members()) {
            ServerPlayer o = server.getPlayerList().getPlayer(u);
            if (o != null) o.sendSystemMessage(message);
        }
    }
}

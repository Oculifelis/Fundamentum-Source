package com.fundamentum.hire;

import com.fundamentum.port.FCommands;
import com.fundamentum.port.FId;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Player commands under {@code /hire} (list, take, order, stance, dismiss, renew, paychest) and operator commands
 * under {@code /fundamentum hire} (offers, give, contracts, loyalty, advance, order).
 */
final class HireCommand {
    private HireCommand() { }

    private static final SuggestionProvider<CommandSourceStack> OFFERS = (c, b) ->
        SharedSuggestionProvider.suggest(Hiring.offers().keySet().stream().map(FId::toString), b);
    private static final SuggestionProvider<CommandSourceStack> ORDERS = (c, b) -> SharedSuggestionProvider.suggest(List.of(
        Hiring.FOLLOW, Hiring.STAY, Hiring.GUARD, Hiring.RECALL, Hiring.DISMISS), b);
    private static final SuggestionProvider<CommandSourceStack> STANCES = (c, b) -> SharedSuggestionProvider.suggest(List.of(
        Hiring.AGGRESSIVE, Hiring.DEFENSIVE, Hiring.PASSIVE), b);
    private static final SuggestionProvider<CommandSourceStack> OWN = (c, b) -> {
        ServerPlayer p = c.getSource().getPlayer();
        return SharedSuggestionProvider.suggest(p == null ? List.of() : Hiring.contracts(p).stream().map(Contract::id).toList(), b);
    };

    static void init() {
        FCommands.listen(d -> d.register(Commands.literal("hire").requires(FCommands.system(com.fundamentum.system.Systems.HIRING))
            .then(Commands.literal("list").executes(c -> list(c, c.getSource().getPlayerOrException())))
            .then(Commands.literal("take")
                .then(Commands.argument("offer", FCommands.id()).suggests(OFFERS)
                    .executes(c -> take(c, 0))
                    .then(Commands.argument("choice", IntegerArgumentType.integer(0))
                        .executes(c -> take(c, IntegerArgumentType.getInteger(c, "choice"))))))
            .then(Commands.literal("order")
                .then(Commands.argument("order", StringArgumentType.word()).suggests(ORDERS)
                    .executes(c -> order(c, c.getSource().getPlayerOrException(), null, null))
                    .then(Commands.argument("contract", StringArgumentType.word()).suggests(OWN)
                        .executes(c -> order(c, c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "contract"), null)))))
            .then(Commands.literal("attack")
                .then(Commands.argument("target", EntityArgument.entity()).executes(HireCommand::attack)))
            .then(Commands.literal("stance")
                .then(Commands.argument("stance", StringArgumentType.word()).suggests(STANCES)
                    .executes(c -> stance(c, null))
                    .then(Commands.argument("contract", StringArgumentType.word()).suggests(OWN)
                        .executes(c -> stance(c, StringArgumentType.getString(c, "contract"))))))
            .then(Commands.literal("dismiss")
                .then(Commands.argument("contract", StringArgumentType.word()).suggests(OWN).executes(HireCommand::dismiss)))
            .then(Commands.literal("renew")
                .then(Commands.argument("contract", StringArgumentType.word()).suggests(OWN).executes(HireCommand::renew)))
            .then(Commands.literal("paychest")
                .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(HireCommand::payChest)))));
        FCommands.listen(d -> d.register(Commands.literal("fundamentum").requires(FCommands.op())
            .then(Commands.literal("hire").requires(FCommands.system(com.fundamentum.system.Systems.HIRING))
                .then(Commands.literal("offers")
                    .then(Commands.argument("player", EntityArgument.player()).executes(HireCommand::offers)))
                .then(Commands.literal("give")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("offer", FCommands.id()).suggests(OFFERS).executes(HireCommand::give))))
                .then(Commands.literal("contracts")
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> list(c, EntityArgument.getPlayer(c, "player")))))
                .then(Commands.literal("order")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("order", StringArgumentType.word()).suggests(ORDERS)
                            .executes(c -> order(c, EntityArgument.getPlayer(c, "player"), null, null))
                            .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> order(c, EntityArgument.getPlayer(c, "player"), null, BlockPosArgument.getBlockPos(c, "pos")))))))
                .then(Commands.literal("loyalty")
                    .then(Commands.argument("contract", StringArgumentType.word())
                        .then(Commands.argument("n", DoubleArgumentType.doubleArg(0)).executes(HireCommand::loyalty))))
                .then(Commands.literal("advance")
                    .then(Commands.argument("contract", StringArgumentType.word())
                        .then(Commands.argument("minutes", DoubleArgumentType.doubleArg(0, 100000)).executes(HireCommand::advance)))))));
    }

    private static void say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    private static int list(CommandContext<CommandSourceStack> c, ServerPlayer p) {
        List<Contract> all = Hiring.contracts(p);
        if (all.isEmpty()) {
            say(c, "No contracts");
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        for (Contract k : all) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(k.id).append(' ').append(k.offer).append(": ").append(k.units.size()).append(" units, ").append(k.order)
                .append(", ").append(k.stance).append(", loyalty ").append(Math.round(k.loyalty));
            if (k.termLeft() >= 0) sb.append(", ").append(k.termLeft() / Offer.MINUTE).append(" min left");
        }
        say(c, sb.toString());
        return all.size();
    }

    private static int take(CommandContext<CommandSourceStack> c, int choice) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Hiring.HireResult r = HireRuntime.take(p, FCommands.getId(c, "offer"), choice);
        if (!r.ok()) {
            c.getSource().sendFailure(Component.literal("Not hired: " + r.refused()));
            return 0;
        }
        say(c, "Hired " + r.contract().units.size() + " (" + r.contract().id + ")");
        return 1;
    }

    private static List<Contract> pick(ServerPlayer p, String id) {
        if (id == null) return Hiring.contracts(p);
        return Hiring.contracts(p).stream().filter(k -> k.id.equals(id)).toList();
    }

    private static int order(CommandContext<CommandSourceStack> c, ServerPlayer p, String id, BlockPos pos) {
        String o = StringArgumentType.getString(c, "order");
        BlockPos at = pos != null ? pos : p.blockPosition();
        Hiring.Order order = Hiring.GUARD.equals(o) ? Hiring.Order.guard(at, 8)
            : Hiring.STAY.equals(o) ? Hiring.Order.stay(pos) : Hiring.Order.of(o);
        int n = 0;
        for (Contract k : pick(p, id)) {
            if (Hiring.order(p, k, order)) n++;
        }
        say(c, o + ": " + n + " contracts");
        return n;
    }

    private static int attack(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Entity t = EntityArgument.getEntity(c, "target");
        if (!(t instanceof LivingEntity le)) return 0;
        int n = 0;
        for (Contract k : Hiring.contracts(p)) {
            if (Hiring.order(p, k, Hiring.Order.attack(le))) n++;
        }
        say(c, "attack: " + n + " contracts");
        return n;
    }

    private static int stance(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String s = StringArgumentType.getString(c, "stance");
        int n = 0;
        for (Contract k : pick(p, id)) {
            if (Hiring.order(p, k, Hiring.Order.of(s))) n++;
        }
        say(c, s + ": " + n + " contracts");
        return n;
    }

    private static int dismiss(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        int n = 0;
        for (Contract k : pick(p, StringArgumentType.getString(c, "contract"))) {
            if (Hiring.order(p, k, Hiring.Order.of(Hiring.DISMISS))) n++;
        }
        say(c, "Dismissed " + n);
        return n;
    }

    private static int renew(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        int n = 0;
        for (Contract k : pick(p, StringArgumentType.getString(c, "contract"))) {
            if (Hiring.renew(p, k)) n++;
        }
        if (n == 0) c.getSource().sendFailure(Component.literal("Not renewed"));
        else say(c, "Renewed " + n);
        return n;
    }

    private static int payChest(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(c, "pos");
        if (!(p.level().getBlockEntity(pos) instanceof net.minecraft.world.Container) || p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 8 * 8) {
            c.getSource().sendFailure(Component.literal("Not a container in reach"));
            return 0;
        }
        int n = Hiring.setPayChest(p, pos);
        say(c, "Pay chest set for " + n + " contracts");
        return n;
    }

    private static int offers(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = EntityArgument.getPlayer(c, "player");
        StringBuilder sb = new StringBuilder();
        for (Hiring.OfferView v : Hiring.offers(p, null, null)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(v.offer().id()).append(v.locked() == null ? " open" : " locked: " + v.locked());
        }
        say(c, sb.length() == 0 ? "No offers" : sb.toString());
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = EntityArgument.getPlayer(c, "player");
        Hiring.HireResult r = Hiring.give(p, FCommands.getId(c, "offer"));
        if (!r.ok()) {
            c.getSource().sendFailure(Component.literal("Not hired: " + r.refused()));
            return 0;
        }
        say(c, "Gave " + r.contract().id);
        return 1;
    }

    private static int loyalty(CommandContext<CommandSourceStack> c) {
        Contract k = Hiring.contract(StringArgumentType.getString(c, "contract"));
        if (k == null) {
            c.getSource().sendFailure(Component.literal("No such contract"));
            return 0;
        }
        Hiring.addLoyalty(k, DoubleArgumentType.getDouble(c, "n") - k.loyalty);
        say(c, k.id + " loyalty " + Math.round(k.loyalty));
        return 1;
    }

    private static int advance(CommandContext<CommandSourceStack> c) {
        Contract k = Hiring.contract(StringArgumentType.getString(c, "contract"));
        if (k == null) {
            c.getSource().sendFailure(Component.literal("No such contract"));
            return 0;
        }
        Hiring.advance(k, (long) (DoubleArgumentType.getDouble(c, "minutes") * Offer.MINUTE));
        say(c, k.id + (Hiring.contract(k.id) == null ? " ended" : " clock " + k.clock / Offer.MINUTE + " min"));
        return 1;
    }
}

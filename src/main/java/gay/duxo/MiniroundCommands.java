package gay.duxo.miniround;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

public final class MiniroundCommands {
    private MiniroundCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                CommandBuildContext buildContext,
                                Commands.CommandSelection selection) {
        LiteralArgumentBuilder<CommandSourceStack> config = Commands.literal("config")
                .requires(MiniroundCommands::isOp)
                .executes(MiniroundCommands::configStatus);
        for (MiniroundConfig.Setting setting : MiniroundConfig.SETTINGS) {
            config.then(settingNode(setting));
        }

        dispatcher.register(Commands.literal("rules")
                .executes(MiniroundCommands::rules));

        // /mace <cooldown|nerf> <add|remove|list> [player]: who is NOT affected by the mace cooldown / nerf
        var mace = Commands.literal("mace").requires(MiniroundCommands::isOp);
        for (String kind : List.of("cooldown", "nerf")) {
            mace.then(Commands.literal(kind)
                    .then(Commands.literal("add")
                            .then(Commands.argument("player", EntityArgument.players())
                                    .executes(ctx -> maceExempt(ctx, kind, true))))
                    .then(Commands.literal("remove")
                            .then(Commands.argument("player", EntityArgument.players())
                                    .executes(ctx -> maceExempt(ctx, kind, false))))
                    .then(Commands.literal("list")
                            .executes(ctx -> maceList(ctx, kind))));
        }
        dispatcher.register(mace);

        dispatcher.register(buildNode());

        // /kr: reopen the Kit Customisation screen with your unsaved kit still in it
        dispatcher.register(Commands.literal("kr")
                .requires(MiniroundCommands::isOp)
                .executes(MiniroundCommands::kitRestore));

        dispatcher.register(Commands.literal("miniround")
                .then(Commands.literal("start")
                        .requires(MiniroundCommands::isOp)
                        .executes(ctx -> start(ctx, ""))
                        .then(Commands.argument("flags", StringArgumentType.greedyString())
                                .suggests(MiniroundCommands::suggestFlags)
                                .executes(ctx -> start(ctx, StringArgumentType.getString(ctx, "flags")))))
                .then(Commands.literal("report")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(MiniroundCommands::report)))
                .then(Commands.literal("kits")
                        .requires(MiniroundCommands::isOp)
                        .executes(MiniroundCommands::kits))
                .then(Commands.literal("stop")
                        .requires(MiniroundCommands::isOp)
                        .executes(MiniroundCommands::stop))
                .then(Commands.literal("coins")
                        .then(coinsAction("add"))
                        .then(coinsAction("remove"))
                        .then(coinsAction("set"))
                        .then(Commands.literal("gift")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                                .executes(MiniroundCommands::gift)))))
                .then(multiplierNode())
                .then(Commands.literal("shop")
                        .executes(MiniroundCommands::shop))
                .then(Commands.literal("bounty")
                        .executes(MiniroundCommands::bounty)
                        .then(Commands.literal("clear")
                                .requires(MiniroundCommands::isOp)
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .executes(MiniroundCommands::bountyClear))))
                .then(giveNode())
                .then(presetNode())
                .then(config));
    }

    private static boolean isOp(CommandSourceStack src) {
        return src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    // ------------------------------------------------------------ round

    /** Tab-complete for "--flag" tokens, skipping ones already typed. Value flags are suggested as --name: */
    private static CompletableFuture<Suggestions> suggestFlags(CommandContext<CommandSourceStack> ctx,
                                                               SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        int cut = remaining.lastIndexOf(' ') + 1;
        String current = remaining.substring(cut).toLowerCase(Locale.ROOT);

        Set<String> usedNames = new LinkedHashSet<>();
        for (String token : remaining.substring(0, cut).trim().split("\\s+")) {
            if (!token.startsWith("--")) continue;
            int colon = token.indexOf(':');
            usedNames.add((colon < 0 ? token.substring(2) : token.substring(2, colon)).toLowerCase(Locale.ROOT));
        }

        SuggestionsBuilder sub = builder.createOffset(builder.getStart() + cut);
        for (String flag : Round.KNOWN_FLAGS) {
            String full = "--" + flag + (Round.VALUE_FLAGS.contains(flag) ? ":" : "");
            if (full.startsWith(current) && !usedNames.contains(flag)) sub.suggest(full);
        }
        return sub.buildFuture();
    }

    private static int start(CommandContext<CommandSourceStack> ctx, String rawFlags) {
        Set<String> flags = new LinkedHashSet<>();
        java.util.Map<String, Integer> values = new java.util.HashMap<>();
        for (String token : rawFlags.trim().split("\\s+")) {
            if (token.isEmpty()) continue;
            String body = token.startsWith("--") ? token.substring(2) : null;
            int colon = body == null ? -1 : body.indexOf(':');
            String name = body == null ? null : (colon < 0 ? body : body.substring(0, colon)).toLowerCase(Locale.ROOT);
            String valueText = colon < 0 ? null : body.substring(colon + 1);

            if (name == null || !Round.KNOWN_FLAGS.contains(name)) {
                ctx.getSource().sendFailure(Component.literal("Unknown flag '" + token + "'. Available: --"
                        + String.join(", --", Round.KNOWN_FLAGS)));
                return 0;
            }
            if (Round.VALUE_FLAGS.contains(name)) {
                Integer number = null;
                try {
                    if (valueText != null) number = Integer.parseInt(valueText);
                } catch (NumberFormatException ignored) {
                    // handled below
                }
                if (number == null || number < 1 || number > 600) {
                    ctx.getSource().sendFailure(Component.literal("--" + name
                            + " needs a number of minutes (1-600), for example --" + name + ":30"));
                    return 0;
                }
                values.put(name, number);
            } else if (valueText != null) {
                ctx.getSource().sendFailure(Component.literal("--" + name + " doesn't take a value."));
                return 0;
            }
            flags.add(name);
        }
        if (flags.contains("kits") && flags.contains("nokit")) {
            ctx.getSource().sendFailure(Component.literal("--kits and --nokit can't be used together."));
            return 0;
        }
        if (flags.contains("kits") && FracturedMinirounds.KITS.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No kits set up yet. Use /miniround kits to add some."));
            return 0;
        }

        Round.start(ctx.getSource().getServer(), flags, values);
        String base = MiniroundConfig.coins
                ? "Miniround started. Coins reset; +" + MiniroundConfig.killReward + " per kill."
                : "Miniround started. (Coins are disabled, so no coins were reset or awarded.)";
        StringBuilder flagText = new StringBuilder();
        for (String flag : flags) {
            flagText.append(" --").append(flag);
            if (values.containsKey(flag)) flagText.append(':').append(values.get(flag));
        }
        String msg = flags.isEmpty() ? base : base + " Flags:" + flagText;
        ctx.getSource().sendSuccess(() -> Component.literal(msg), true);
        return 1;
    }

    private static int maceExempt(CommandContext<CommandSourceStack> ctx, String kind, boolean exempt)
            throws CommandSyntaxException {
        int changed = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(ctx, "player")) {
            if (MaceLimiter.setExempt(kind, p, exempt)) {
                changed++;
                String name = p.getScoreboardName();
                String what = kind.equals("cooldown") ? "the mace cooldown" : "the mace damage limit";
                ctx.getSource().sendSuccess(() -> Component.literal(exempt
                        ? name + " is no longer affected by " + what + "."
                        : name + " is affected by " + what + " again."), true);
            }
        }
        if (changed == 0) {
            ctx.getSource().sendFailure(Component.literal(exempt
                    ? "That player is already exempt."
                    : "That player isn't on the exempt list."));
        }
        return changed;
    }

    private static int maceList(CommandContext<CommandSourceStack> ctx, String kind) {
        List<String> names = MaceLimiter.exemptNames(kind);
        String what = kind.equals("cooldown") ? "the mace cooldown" : "the mace damage limit";
        ctx.getSource().sendSuccess(() -> Component.literal(names.isEmpty()
                ? "Everybody is affected by " + what + "."
                : "Not affected by " + what + ": " + String.join(", ", names)), false);
        return names.size();
    }

    private static int kitRestore(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!KitEditor.restore(ctx.getSource().getPlayerOrException())) {
            ctx.getSource().sendFailure(Component.literal(
                    "You have no unsaved kit. Turn on edit mode in /miniround kits and click a kit slot to start one."));
            return 0;
        }
        return 1;
    }

    private static int rules(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!MiniroundConfig.rules) {
            ctx.getSource().sendFailure(Component.literal("The rules chest is disabled."));
            return 0;
        }
        RulesMenu.open(ctx.getSource().getPlayerOrException());
        return 1;
    }

    private static int report(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!MiniroundConfig.reports) {
            ctx.getSource().sendFailure(Component.literal("Reports are disabled."));
            return 0;
        }
        ServerPlayer reporter = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        if (target == reporter) {
            ctx.getSource().sendFailure(Component.literal("You can't report yourself."));
            return 0;
        }
        int wait = Reports.cooldownLeft(reporter);
        if (wait > 0) {
            ctx.getSource().sendFailure(Component.literal("Please wait " + wait + "s before reporting again."));
            return 0;
        }
        ReportReasonMenu.open(reporter, target.getUUID(), target.getScoreboardName());
        return 1;
    }

    private static int kits(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        KitMenu.open(ctx.getSource().getPlayerOrException(), true);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        Round.stop(ctx.getSource().getServer());
        WinSequence.cancel(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal("Miniround stopped."), true);
        return 1;
    }

    // ------------------------------------------------------------ coins

    private static LiteralArgumentBuilder<CommandSourceStack> coinsAction(String action) {
        return Commands.literal(action)
                .requires(MiniroundCommands::isOp)
                .then(Commands.argument("player", EntityArgument.players())
                        .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                .executes(ctx -> coins(ctx, action))));
    }

    private static int coins(CommandContext<CommandSourceStack> ctx, String action) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "player");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");

        for (ServerPlayer p : players) {
            switch (action) {
                case "add" -> Coins.addMultiplied(p, amount);
                case "remove" -> Coins.set(p, Math.max(0, Coins.get(p) - amount));
                case "set" -> Coins.set(p, amount);
                default -> { }
            }
        }

        String verb = switch (action) {
            case "add" -> "Added " + amount + " coins (before multipliers) to ";
            case "remove" -> "Removed " + amount + " coins from ";
            default -> "Set coins to " + amount + " for ";
        };
        String who = players.size() == 1
                ? players.iterator().next().getScoreboardName()
                : players.size() + " players";
        ctx.getSource().sendSuccess(() -> Component.literal(verb + who + "."), true);
        return players.size();
    }

    // ------------------------------------------------------------ multipliers

    /** Who a multiplier command applies to. */
    private record Targets(Collection<UUID> ids, String label, boolean all) {}

    private interface TargetResolver {
        Targets resolve(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    /** A player name or selector (online players only). */
    private static Targets playerTargets(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "player");
        List<UUID> ids = new ArrayList<>();
        for (ServerPlayer p : players) ids.add(p.getUUID());
        String label = players.size() == 1 ? players.iterator().next().getScoreboardName() : players.size() + " players";
        return new Targets(ids, label, false);
    }

    /** "*": everybody, including players who are offline. */
    private static Targets everybody(CommandContext<CommandSourceStack> ctx) {
        Set<UUID> ids = Multipliers.allKnownPlayers(ctx.getSource().getServer());
        return new Targets(ids, "everybody (" + ids.size() + " players)", true);
    }

    /**
     * /miniround multiplier reset [player|*]
     * /miniround multiplier <player|*> <add|remove|list> ...
     */
    private static LiteralArgumentBuilder<CommandSourceStack> multiplierNode() {
        var root = Commands.literal("multiplier").requires(MiniroundCommands::isOp);

        root.then(Commands.literal("reset")
                .executes(MiniroundCommands::multiplierResetSelf)
                .then(Commands.literal("*")
                        .executes(ctx -> multiplierReset(ctx, MiniroundCommands::everybody)))
                .then(Commands.argument("player", EntityArgument.players())
                        .executes(ctx -> multiplierReset(ctx, MiniroundCommands::playerTargets))));

        var everyone = Commands.literal("*");
        for (var node : multiplierActions(MiniroundCommands::everybody)) everyone.then(node);
        root.then(everyone);

        var player = Commands.argument("player", EntityArgument.players());
        for (var node : multiplierActions(MiniroundCommands::playerTargets)) player.then(node);
        root.then(player);
        return root;
    }

    private static List<LiteralArgumentBuilder<CommandSourceStack>> multiplierActions(TargetResolver targets) {
        var add = Commands.literal("add");
        var remove = Commands.literal("remove");
        for (String type : Multipliers.TYPES) {
            add.then(Commands.literal(type)
                    .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.01, 1000))
                            .executes(ctx -> multiplierAdd(ctx, targets, type))));
            remove.then(Commands.literal(type)
                    .executes(ctx -> multiplierRemove(ctx, targets, type, null))
                    .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.01, 1000))
                            .executes(ctx -> multiplierRemove(ctx, targets, type,
                                    DoubleArgumentType.getDouble(ctx, "value")))));
        }
        var list = Commands.literal("list").executes(ctx -> multiplierList(ctx, targets));
        return List.of(add, remove, list);
    }

    private static int multiplierAdd(CommandContext<CommandSourceStack> ctx, TargetResolver resolver, String type)
            throws CommandSyntaxException {
        Targets t = resolver.resolve(ctx);
        double value = DoubleArgumentType.getDouble(ctx, "value");
        Multipliers.addAll(t.ids(), type, value);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Added a x" + Fmt.num(value) + " " + type + " multiplier to " + t.label() + "."), true);
        return t.ids().size();
    }

    private static int multiplierRemove(CommandContext<CommandSourceStack> ctx, TargetResolver resolver,
                                        String type, Double value) throws CommandSyntaxException {
        Targets t = resolver.resolve(ctx);
        int removed = Multipliers.removeAll(t.ids(), type, value);
        if (removed == 0) {
            ctx.getSource().sendFailure(Component.literal("Nothing to remove: no matching " + type + " multiplier."));
            return 0;
        }
        String what = value == null ? "every " + type + " multiplier" : "a x" + Fmt.num(value) + " " + type + " multiplier";
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Removed " + what + " from " + t.label() + " (" + removed + " removed)."), true);
        return removed;
    }

    private static int multiplierResetSelf(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer self = ctx.getSource().getPlayerOrException();
        return finishReset(ctx, new Targets(List.of(self.getUUID()), self.getScoreboardName(), false));
    }

    private static int multiplierReset(CommandContext<CommandSourceStack> ctx, TargetResolver resolver)
            throws CommandSyntaxException {
        return finishReset(ctx, resolver.resolve(ctx));
    }

    /** Clears the manual multipliers (wins and win streak come from the scoreboards, see /scoreboard). */
    private static int finishReset(CommandContext<CommandSourceStack> ctx, Targets t) {
        int count = Multipliers.reset(t.ids());
        if (count == 0) {
            ctx.getSource().sendFailure(Component.literal(t.all()
                    ? "Nobody has any custom multipliers."
                    : t.label() + " has no custom multipliers."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(t.all()
                ? "Reset all custom multipliers (" + count + " players had some)."
                : "Reset the custom multipliers of " + t.label() + "."), true);
        return count;
    }

    /**
     * Specific players: their full breakdown (what 100 coins would become right now).
     * "*": every player who has custom multipliers, online or not.
     */
    private static int multiplierList(CommandContext<CommandSourceStack> ctx, TargetResolver resolver)
            throws CommandSyntaxException {
        Targets t = resolver.resolve(ctx);
        MinecraftServer server = ctx.getSource().getServer();

        if (t.all()) {
            Set<UUID> with = Multipliers.withEntries();
            if (with.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal("Nobody has custom multipliers."), false);
                return 0;
            }
            for (UUID id : with) {
                ServerPlayer online = server.getPlayerList().getPlayer(id);
                String name = online != null ? online.getScoreboardName() : id + " (offline)";
                String line = name + ": " + String.join(", ", Multipliers.describeManual(id));
                ctx.getSource().sendSuccess(() -> Component.literal(line), false);
            }
            return with.size();
        }

        for (UUID id : t.ids()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            Multipliers.Breakdown bd = Multipliers.compute(p, 100);
            StringBuilder sb = new StringBuilder(p.getScoreboardName()).append(":");
            if (bd.factors().isEmpty()) sb.append(" no multipliers");
            for (Multipliers.Factor f : bd.factors()) {
                sb.append("\n  x").append(Fmt.num(f.value())).append(" for ").append(f.label());
            }
            sb.append("\n  100 coins would become ").append(bd.result());
            String text = sb.toString();
            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        }
        return 1;
    }

    private static int gift(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!MiniroundConfig.coins || !MiniroundConfig.gifting) {
            ctx.getSource().sendFailure(Component.literal("Gifting coins is disabled."));
            return 0;
        }
        ServerPlayer sender = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");

        if (target == sender) {
            ctx.getSource().sendFailure(Component.literal("You can't gift coins to yourself."));
            return 0;
        }
        int have = Coins.get(sender);
        if (have < amount) {
            ctx.getSource().sendFailure(Component.literal("You only have " + have + " coins."));
            return 0;
        }
        Coins.add(sender, -amount, "to " + target.getScoreboardName());
        Coins.add(target, amount, "from " + sender.getScoreboardName());
        return 1;
    }

    // ------------------------------------------------------------ shop / bounty

    private static int shop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!MiniroundConfig.shop) {
            ctx.getSource().sendFailure(Component.literal("The shop is disabled."));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ShopMenu.open(player, FracturedMinirounds.SHOP);
        return 1;
    }

    private static int bounty(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!MiniroundConfig.bounties) {
            ctx.getSource().sendFailure(Component.literal("Bounties are disabled."));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BountyBoardMenu.open(player);
        return 1;
    }

    private static int bountyClear(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        BountyData.Bounty removed = FracturedMinirounds.BOUNTIES.removeByName(name);
        if (removed == null) {
            ctx.getSource().sendFailure(Component.literal("No bounty on " + name + "."));
            return 0;
        }
        FracturedMinirounds.BOUNTIES.save();
        ctx.getSource().sendSuccess(() -> Component.literal("Removed the bounty on " + removed.name
                + " (no refund)."), true);
        return 1;
    }

    // ------------------------------------------------------------ /build

    private static CompletableFuture<Suggestions> suggestTeamMembers(CommandContext<CommandSourceStack> ctx,
                                                                     SuggestionsBuilder builder) {
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) {
            BuildTeams.Team team = BuildTeams.teamOf(p.getUUID());
            if (team != null) {
                String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
                for (String name : team.members.values()) {
                    if (name.toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(name);
                }
            }
        }
        return builder.buildFuture();
    }

    /**
     * /build team create <name> | invite <player> | accept | leave | kick <name> | sethome
     * /build judge   (ops)
     */
    private static LiteralArgumentBuilder<CommandSourceStack> buildNode() {
        return Commands.literal("build")
                .then(Commands.literal("team")
                        .then(Commands.literal("create")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> buildTeam(ctx, p -> BuildTeams.create(p,
                                                StringArgumentType.getString(ctx, "name"))))))
                        .then(Commands.literal("invite")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                            return buildTeam(ctx, p -> BuildTeams.invite(p, target));
                                        })))
                        .then(Commands.literal("accept")
                                .executes(ctx -> buildTeam(ctx, BuildTeams::accept)))
                        .then(Commands.literal("leave")
                                .executes(ctx -> buildTeam(ctx, BuildTeams::leave)))
                        .then(Commands.literal("kick")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .suggests(MiniroundCommands::suggestTeamMembers)
                                        .executes(ctx -> buildTeam(ctx, p -> BuildTeams.kick(p,
                                                StringArgumentType.getString(ctx, "player"))))))
                        .then(Commands.literal("sethome")
                                .executes(ctx -> buildTeam(ctx, BuildTeams::setHome))))
                .then(Commands.literal("judge")
                        .requires(MiniroundCommands::isOp)
                        .executes(ctx -> {
                            BuildJudgeMenu.open(ctx.getSource().getPlayerOrException());
                            return 1;
                        }));
    }

    private interface TeamAction {
        String run(ServerPlayer player);
    }

    /** Runs a team action for the player who typed the command; a returned message is an error. */
    private static int buildTeam(CommandContext<CommandSourceStack> ctx, TeamAction action) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!BuildComp.isActive()) {
            ctx.getSource().sendFailure(Component.literal("There is no build competition right now."));
            return 0;
        }
        String error = action.run(player);
        if (error != null) {
            ctx.getSource().sendFailure(Component.literal(error));
            return 0;
        }
        return 1;
    }

    // ------------------------------------------------------------ custom items

    /** /miniround give <players> respawn_star [amount] */
    private static LiteralArgumentBuilder<CommandSourceStack> giveNode() {
        return Commands.literal("give")
                .requires(MiniroundCommands::isOp)
                .then(Commands.argument("player", EntityArgument.players())
                        .then(Commands.literal("respawn_star")
                                .executes(ctx -> giveStar(ctx, 1))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 2304))
                                        .executes(ctx -> giveStar(ctx, IntegerArgumentType.getInteger(ctx, "amount"))))));
    }

    private static int giveStar(CommandContext<CommandSourceStack> ctx, int amount) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "player");
        for (ServerPlayer p : players) RespawnStar.give(p, amount);
        String who = players.size() == 1 ? players.iterator().next().getScoreboardName() : players.size() + " players";
        ctx.getSource().sendSuccess(() -> Component.literal("Gave " + amount + " Respawn Star"
                + (amount == 1 ? "" : "s") + " to " + who + "."), true);
        return players.size();
    }

    // ------------------------------------------------------------ presets

    private static CompletableFuture<Suggestions> suggestPresets(CommandContext<CommandSourceStack> ctx,
                                                                 SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String name : Presets.names()) {
            if (name.toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(name);
        }
        return builder.buildFuture();
    }

    /** /miniround preset <add|set|remove> <name>  and  /miniround preset list */
    private static LiteralArgumentBuilder<CommandSourceStack> presetNode() {
        return Commands.literal("preset")
                .requires(MiniroundCommands::isOp)
                .then(Commands.literal("add")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(MiniroundCommands::presetAdd)))
                .then(Commands.literal("set")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests(MiniroundCommands::suggestPresets)
                                .executes(MiniroundCommands::presetSet)))
                .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests(MiniroundCommands::suggestPresets)
                                .executes(MiniroundCommands::presetRemove)))
                .then(Commands.literal("list")
                        .executes(MiniroundCommands::presetList));
    }

    private static boolean checkPresetName(CommandContext<CommandSourceStack> ctx, String name) {
        if (Presets.isValidName(name)) return true;
        ctx.getSource().sendFailure(Component.literal(
                "Preset names can only use letters, numbers, - and _ (max 32 characters)."));
        return false;
    }

    private static int presetAdd(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        if (!checkPresetName(ctx, name)) return 0;
        if (Presets.exists(name)) {
            ctx.getSource().sendFailure(Component.literal("A preset called '" + name
                    + "' already exists. Remove it first with /miniround preset remove " + name + "."));
            return 0;
        }
        try {
            Presets.Result saved = Presets.create(name, ctx.getSource().getServer());
            ctx.getSource().sendSuccess(() -> Component.literal("Saved preset '" + name + "' ("
                    + saved.settings() + " settings, " + saved.kits() + " kits, " + saved.ruleItems()
                    + " rule items, " + saved.shopItems() + " shop items) to config/miniround-presets/"
                    + name + ".json."), true);
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Could not save preset {}", name, e);
            ctx.getSource().sendFailure(Component.literal("Could not save the preset (see the server log)."));
            return 0;
        }
        return 1;
    }

    private static int presetSet(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        if (!checkPresetName(ctx, name)) return 0;
        if (!Presets.exists(name)) {
            ctx.getSource().sendFailure(Component.literal("No preset called '" + name + "'."));
            return 0;
        }
        try {
            Presets.Result r = Presets.apply(name, ctx.getSource().getServer());
            ctx.getSource().sendSuccess(() -> Component.literal("Switched to preset '" + name + "' ("
                    + r.settings() + " settings, " + r.kits() + " kits, " + r.ruleItems() + " rule items, "
                    + r.shopItems() + " shop items)."), true);
            return 1;
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Could not load preset {}", name, e);
            ctx.getSource().sendFailure(Component.literal("Could not read the preset file (see the server log)."));
            return 0;
        }
    }

    private static int presetRemove(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        if (!checkPresetName(ctx, name)) return 0;
        try {
            if (!Presets.remove(name)) {
                ctx.getSource().sendFailure(Component.literal("No preset called '" + name + "'."));
                return 0;
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Could not delete preset {}", name, e);
            ctx.getSource().sendFailure(Component.literal("Could not delete the preset (see the server log)."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Removed preset '" + name + "'."), true);
        return 1;
    }

    private static int presetList(CommandContext<CommandSourceStack> ctx) {
        List<String> names = Presets.names();
        ctx.getSource().sendSuccess(() -> Component.literal(names.isEmpty()
                ? "No presets yet. Create one with /miniround preset add <name>."
                : "Presets: " + String.join(", ", names)), false);
        return names.size();
    }

    // ------------------------------------------------------------ config

    /** /miniround config <name>  shows the value;  /miniround config <name> <value>  changes it. */
    private static LiteralArgumentBuilder<CommandSourceStack> settingNode(MiniroundConfig.Setting setting) {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(setting.name)
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            setting.name + " = " + setting.display() + "  (" + setting.description + ")"), false);
                    return 1;
                });
        if (setting.isBool) {
            node.then(Commands.argument("value", BoolArgumentType.bool())
                    .executes(ctx -> applySetting(ctx, setting,
                            BoolArgumentType.getBool(ctx, "value") ? 1 : 0)));
        } else if (setting.isDouble) {
            node.then(Commands.argument("value", DoubleArgumentType.doubleArg(setting.minD, setting.maxD))
                    .executes(ctx -> {
                        setting.setDouble(DoubleArgumentType.getDouble(ctx, "value"));
                        return finishSetting(ctx, setting);
                    }));
        } else {
            node.then(Commands.argument("value", IntegerArgumentType.integer(setting.min, setting.max))
                    .executes(ctx -> applySetting(ctx, setting,
                            IntegerArgumentType.getInteger(ctx, "value"))));
        }
        return node;
    }

    private static int applySetting(CommandContext<CommandSourceStack> ctx,
                                    MiniroundConfig.Setting setting, int value) {
        setting.setInt(value);
        return finishSetting(ctx, setting);
    }

    private static int finishSetting(CommandContext<CommandSourceStack> ctx, MiniroundConfig.Setting setting) {
        MiniroundConfig.save();
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Miniround: " + setting.name + " = " + setting.display()), true);
        return 1;
    }

    private static int configStatus(CommandContext<CommandSourceStack> ctx) {
        MutableComponent msg = Component.literal("Miniround config:");
        for (MiniroundConfig.Setting s : MiniroundConfig.SETTINGS) {
            msg.append(Component.literal("\n " + s.name + " = ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(s.display()).withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal("  " + s.description).withStyle(ChatFormatting.GRAY));
        }
        msg.append(Component.literal("\nChange with /miniround config <setting> <value>").withStyle(ChatFormatting.GRAY));
        ctx.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
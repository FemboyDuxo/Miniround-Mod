package gay.duxo.miniround;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** Wrapper around the "coins" scoreboard objective. */
public final class Coins {
    public static final String OBJECTIVE = "coins";

    private Coins() {}

    public static Objective objective(MinecraftServer server) {
        Scoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective(OBJECTIVE);
        if (o == null) {
            o = sb.addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY, Component.literal("Coins"),
                    ObjectiveCriteria.RenderType.INTEGER, true, null);
        }
        return o;
    }

    public static int get(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        return server.getScoreboard().getOrCreatePlayerScore(player, objective(server)).get();
    }

    /** Sets the player's coins (animated on the action bar). */
    public static void set(ServerPlayer player, int value) {
        MinecraftServer server = player.level().getServer();
        ScoreAccess score = server.getScoreboard().getOrCreatePlayerScore(player, objective(server));
        int old = score.get();
        score.set(value);
        CoinAnimator.start(player, old, value);
    }

    public static void add(ServerPlayer player, int amount) {
        add(player, amount, null);
    }

    /** @param note shown in the action bar after the +/- amount, e.g. "from Steve" */
    public static void add(ServerPlayer player, int amount, String note) {
        MinecraftServer server = player.level().getServer();
        if (amount == 0) return;
        ScoreAccess score = server.getScoreboard().getOrCreatePlayerScore(player, objective(server));
        int old = score.get();
        int now = old + amount;
        score.set(now);
        CoinAnimator.start(player, old, now, note);
    }

    /**
     * Adds coins with the player's multipliers applied (/miniround coins add).
     * Gifts, remove and set never use this.
     * @return the amount actually added
     */
    public static int addMultiplied(ServerPlayer player, int base) {
        return reward(player, base, 0, null);
    }

    /**
     * A kill payout: {@code base} gets the player's multipliers, then {@code stolen} coins (taken from a
     * final-kill victim, see Rewards) are added on top, unmultiplied.
     * @return the total added
     */
    public static int reward(ServerPlayer player, int base, int stolen, String stolenFrom) {
        Multipliers.Breakdown computed = Multipliers.compute(player, base);
        Multipliers.Breakdown bd = new Multipliers.Breakdown(
                computed.base(), computed.factors(), computed.result(), stolen, stolenFrom);
        int total = bd.result() + stolen;
        if (total == 0) return 0;
        MinecraftServer server = player.level().getServer();
        ScoreAccess score = server.getScoreboard().getOrCreatePlayerScore(player, objective(server));
        int old = score.get();
        int now = old + total;
        score.set(now);
        CoinAnimator.startMultiplied(player, old, now, bd);
        return total;
    }

    /** Wipes the coins score of everyone (online or offline) and zeroes online players. */
    public static void resetAll(MinecraftServer server) {
        Scoreboard sb = server.getScoreboard();
        Objective o = objective(server);
        // Remember what online players had so the action bar can count down to 0.
        java.util.Map<ServerPlayer, Integer> before = new java.util.HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            before.put(p, sb.getOrCreatePlayerScore(p, o).get());
        }
        List<ScoreHolder> tracked = List.copyOf(sb.getTrackedPlayers());
        for (ScoreHolder holder : tracked) {
            sb.resetSinglePlayerScore(holder, o);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            sb.getOrCreatePlayerScore(p, o).set(0);
            CoinAnimator.start(p, before.getOrDefault(p, 0), 0);
        }
    }
}
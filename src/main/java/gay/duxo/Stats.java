package gay.duxo.miniround;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** The "wins" scoreboard and the "win_streak" counter (both normal scoreboard objectives). */
public final class Stats {
    public static final String WINS = "wins";
    public static final String STREAK = "win_streak";

    private Stats() {}

    private static Objective objective(MinecraftServer server, String name, String display) {
        Scoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective(name);
        if (o == null) {
            o = sb.addObjective(name, ObjectiveCriteria.DUMMY, Component.literal(display),
                    ObjectiveCriteria.RenderType.INTEGER, true, null);
        }
        return o;
    }

    private static int get(ServerPlayer p, String name, String display) {
        MinecraftServer server = p.level().getServer();
        return server.getScoreboard().getOrCreatePlayerScore(p, objective(server, name, display)).get();
    }

    private static void set(ServerPlayer p, String name, String display, int value) {
        MinecraftServer server = p.level().getServer();
        server.getScoreboard().getOrCreatePlayerScore(p, objective(server, name, display)).set(value);
    }

    public static int wins(ServerPlayer p) {
        return get(p, WINS, "Wins");
    }

    public static int streak(ServerPlayer p) {
        return get(p, STREAK, "Win Streak");
    }

    /** The winner gets +1 win and +1 streak; every other online player's streak resets to 0. */
    public static void recordWin(MinecraftServer server, ServerPlayer winner) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p == winner) {
                set(p, WINS, "Wins", wins(p) + 1);
                set(p, STREAK, "Win Streak", streak(p) + 1);
            } else {
                set(p, STREAK, "Win Streak", 0);
            }
        }
    }
}
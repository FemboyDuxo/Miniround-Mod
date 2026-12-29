package gay.duxo.miniround;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

/** Reads the Life Series teams. Edit the constants if your team names differ. */
public final class Teams {
    public static final String FINAL_LIFE = "lives_1";
    public static final String DEAD_1 = "lives_0";
    public static final String DEAD_2 = "watcher";

    private Teams() {}

    public static String teamOf(ServerPlayer p) {
        PlayerTeam team = p.level().getServer().getScoreboard().getPlayersTeam(p.getScoreboardName());
        return team == null ? null : team.getName();
    }

    /** On their last life: a death now is a final death. */
    public static boolean isFinalLife(ServerPlayer p) {
        String team = teamOf(p);
        if (FINAL_LIFE.equals(team)) return true;
        // On the Naughty List the team no longer says how many lives someone has: ask the scoreboard.
        return LivesTeams.NAUGHTY.equals(team) && LifeSeries.get(p) == 1;
    }

    /** Alive = not a spectator and not on a "dead" team. */
    public static boolean isAlive(ServerPlayer p) {
        if (p.isSpectator()) return false;
        String team = teamOf(p);
        return !DEAD_1.equals(team) && !DEAD_2.equals(team);
    }

    public static int aliveCount(MinecraftServer server) {
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isAlive(p)) n++;
        }
        return n;
    }
}
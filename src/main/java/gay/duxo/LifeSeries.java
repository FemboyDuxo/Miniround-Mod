package gay.duxo.miniround;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;

/**
 * Bridge to the Life Series mod. Lives are READ from its "Lives" scoreboard objective and
 * CHANGED through its /lives command, so the mod can update colours, death state etc.
 */
public final class LifeSeries {
    private LifeSeries() {}

    private static Objective objective(MinecraftServer server) {
        Objective o = server.getScoreboard().getObjective("Lives");
        if (o == null) o = server.getScoreboard().getObjective("lives");
        return o;
    }

    public static boolean available(MinecraftServer server) {
        return objective(server) != null;
    }

    public static int get(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Objective o = objective(server);
        if (o == null) return 0;
        ReadOnlyScoreInfo info = server.getScoreboard().getPlayerScoreInfo(player, o);
        return info == null ? 0 : info.value();
    }

    /** /lives set <player> <amount> */
    public static void set(ServerPlayer player, int amount) {
        run(player, "lives set " + player.getScoreboardName() + " " + amount);
    }

    public static void add(ServerPlayer player, int amount) {
        run(player, "lives add " + player.getScoreboardName() + " " + amount);
    }

    public static void remove(ServerPlayer player, int amount) {
        run(player, "lives remove " + player.getScoreboardName() + " " + amount);
    }

    private static void run(ServerPlayer player, String command) {
        MinecraftServer server = player.level().getServer();
        CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
        server.getCommands().performPrefixedCommand(source, command);
    }
}
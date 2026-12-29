package gay.duxo.miniround;

import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Win sequence: when a final death leaves exactly one player alive, the server tick rate drops
 * to a crawl, holds for a moment, then eases back up to 20 TPS.
 * Timing uses real (wall-clock) time, so the slow-motion doesn't stretch its own recovery.
 */
public final class WinSequence {
    private static final double HOLD_SECONDS = 1.5;
    private static final double NORMAL_TPS = 20.0;

    private static boolean active = false;
    private static long startNanos;
    private static double lastRate = NORMAL_TPS;

    private WinSequence() {}

    /**
     * Call right before a final death is carried out. If this death leaves exactly one player
     * alive, the win sequence starts (if enabled).
     * @return the winner (the one player still alive), or null if the game isn't over
     */
    public static ServerPlayer onFinalDeath(ServerPlayer victim) {
        MinecraftServer server = victim.level().getServer();
        if (!Teams.isAlive(victim)) return null;
        if (Teams.aliveCount(server) != 2) return null; // victim + exactly one other

        ServerPlayer winner = null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p != victim && Teams.isAlive(p)) winner = p;
        }
        if (MiniroundConfig.winSequence) start(server);
        return winner;
    }

    public static void start(MinecraftServer server) {
        active = true;
        startNanos = System.nanoTime();
        setRate(server, MiniroundConfig.winMinTps, true);
    }

    public static void cancel(MinecraftServer server) {
        if (!active) return;
        active = false;
        setRate(server, NORMAL_TPS, true);
    }

    /** Real-time length of the whole sequence (hold + recovery), in seconds. */
    public static double durationSeconds() {
        return HOLD_SECONDS + MiniroundConfig.winRecoverySeconds;
    }

    public static boolean isActive() {
        return active;
    }

    public static void tick(MinecraftServer server) {
        if (!active) return;
        double elapsed = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        double t = (elapsed - HOLD_SECONDS) / MiniroundConfig.winRecoverySeconds;

        if (t <= 0) {
            setRate(server, MiniroundConfig.winMinTps, false);
        } else if (t >= 1) {
            active = false;
            setRate(server, NORMAL_TPS, true);
        } else {
            double min = MiniroundConfig.winMinTps;
            setRate(server, min + (NORMAL_TPS - min) * easeInOutCubic(t), false);
        }
    }

    private static double easeInOutCubic(double t) {
        return t < 0.5 ? 4.0 * t * t * t : 1.0 - Math.pow(-2.0 * t + 2.0, 3) / 2.0;
    }

    private static void setRate(MinecraftServer server, double rate, boolean force) {
        if (!force && Math.abs(rate - lastRate) < 0.05) return;
        lastRate = rate;
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
        server.getCommands().performPrefixedCommand(src, String.format(Locale.ROOT, "tick rate %.2f", rate));
    }
}
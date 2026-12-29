package gay.duxo.miniround;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What happens when someone wins: a title for everybody,
 *     <Player>
 *     Won the Miniround!
 * and then, once the win sequence (slow motion) is over and the title has been up for a while,
 * the round is stopped exactly like /miniround stop.
 * Timing uses real time, so the slow motion doesn't stretch it.
 */
public final class WinFinish {
    private static boolean pending = false;
    private static long stopAtNanos;

    // The title is shown a little late so it isn't overwritten by Life Series' own final-death title.
    private static boolean titlePending = false;
    private static long titleAtNanos;
    private static String titleName;

    private WinFinish() {}

    public static void start(MinecraftServer server, ServerPlayer winner) {
        if (MiniroundConfig.winTitle) {
            if (MiniroundConfig.winTitleDelayTicks <= 0) {
                showTitle(server, winner.getScoreboardName());
            } else {
                // 1 tick = 50 ms of real time, so slow motion doesn't stretch the delay
                titlePending = true;
                titleAtNanos = System.nanoTime() + MiniroundConfig.winTitleDelayTicks * 50_000_000L;
                titleName = winner.getScoreboardName();
            }
        }

        if (MiniroundConfig.winAutoStop) {
            double seconds = MiniroundConfig.winStopDelaySeconds + MiniroundConfig.winTitleDelayTicks / 20.0;
            if (MiniroundConfig.winSequence) seconds += WinSequence.durationSeconds();
            pending = true;
            stopAtNanos = System.nanoTime() + (long) (seconds * 1_000_000_000L);
        }
    }

    /** Called by /miniround stop and /miniround start so an old countdown can't stop a new round. */
    public static void cancel() {
        pending = false;
        titlePending = false;
    }

    public static void tick(MinecraftServer server) {
        if (titlePending && System.nanoTime() >= titleAtNanos) {
            titlePending = false;
            showTitle(server, titleName);
        }
        if (!pending || System.nanoTime() < stopAtNanos) return;
        pending = false;
        Round.stop(server);
        WinSequence.cancel(server);
    }

    private static void showTitle(MinecraftServer server, String winnerName) {
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
        // fade in 0.5s, stay 10s, fade out 1s (in game ticks; they run slower during the slow motion)
        server.getCommands().performPrefixedCommand(src, "title @a times 10 200 20");
        server.getCommands().performPrefixedCommand(src,
                "title @a subtitle {\"text\":\"Won the Miniround!\",\"color\":\"yellow\"}");
        server.getCommands().performPrefixedCommand(src,
                "title @a title {\"text\":\"" + winnerName + "\",\"color\":\"gold\",\"bold\":true}");
    }
}
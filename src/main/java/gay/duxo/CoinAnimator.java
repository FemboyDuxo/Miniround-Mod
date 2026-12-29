package gay.duxo.miniround;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The coins counter on the action bar.
 *  - It stays on screen all the time (setting coin_bar) and is re-sent so it never fades.
 *  - When coins are added with multipliers it first walks through each multiplier:
 *        Coins: 0  (+10 - x1.2 x1.1 x1.5 for 1 win streak, 1 win, final life)
 *        Coins: 0  (+12 - x1.1 x1.5 for 1 win, final life)
 *        Coins: 0  (+13 - x1.5 for final life)
 *        Coins: 0  (+20)
 *    A final kill steals the victim's coins, shown as a second amount: (+10 +17 from Steve).
 *  - Then the number counts to its new value with an ease-out quint curve.
 *  - Short messages (message()) take over the bar for a few seconds, then the counter returns.
 */
public final class CoinAnimator {
    /** Ticks the old amount is held before counting starts (20 ticks = 1 second). */
    private static final int HOLD_TICKS = 10;
    /** Ticks the count takes (40 = 2 seconds). */
    private static final int ANIMATE_TICKS = 40;
    /** Ticks each multiplier step is shown. */
    private static final int STEP_TICKS = 18;
    /** How long a temporary message (e.g. "Not enough coins") keeps the bar. */
    private static final int OVERRIDE_TICKS = 60;
    /** The bar is re-sent this often so vanilla never fades it out. */
    private static final int RESEND_TICKS = 30;

    private static final class State {
        double from;           // where the current count started
        int to;
        int age;
        int hold = HOLD_TICKS;
        double current;
        boolean finished;
        String note;           // e.g. "from Steve" / "to Alex"; null for none

        // multiplier walkthrough (null when there is none)
        Multipliers.Breakdown breakdown;
        int step;
        int stepAge;

        State(double from, int to) {
            this.from = from;
            this.to = to;
            this.current = from;
        }
    }

    private static final class Bar {
        Component last;
        int sinceSend;
        int overrideLeft;
        boolean idleShown;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Bar> BARS = new HashMap<>();

    private CoinAnimator() {}

    /** Ease-out quint: very fast at the start, then a long, gentle slowdown into the final number. */
    private static double ease(double t) {
        return 1.0 - Math.pow(1.0 - t, 5);
    }

    // ---------------------------------------------------------------- starting animations

    public static void start(ServerPlayer player, int oldValue, int newValue) {
        begin(player, oldValue, newValue, null, null);
    }

    /** @param note text shown after the +/- amount, e.g. "from Steve" */
    public static void start(ServerPlayer player, int oldValue, int newValue, String note) {
        begin(player, oldValue, newValue, note, null);
    }

    /** Coins were added with multipliers: walk through them first, then count. */
    public static void startMultiplied(ServerPlayer player, int oldValue, int newValue, Multipliers.Breakdown bd) {
        begin(player, oldValue, newValue, null, bd.factors().isEmpty() && bd.stolen() <= 0 ? null : bd);
    }

    private static void begin(ServerPlayer player, int oldValue, int newValue, String note,
                              Multipliers.Breakdown breakdown) {
        if (!MiniroundConfig.coins || !MiniroundConfig.coinAnimation || oldValue == newValue) return;
        State existing = STATES.get(player.getUUID());
        // A change landed mid-animation: continue from what is currently displayed.
        State s = new State(existing == null ? oldValue : existing.current, newValue);
        s.note = note;
        if (breakdown != null) {
            s.breakdown = breakdown;
            s.hold = 0; // the last multiplier step already acts as the pause
            if (breakdown.stolen() > 0) s.note = "from " + breakdown.stolenFrom();
        }
        STATES.put(player.getUUID(), s);
    }

    /** Shows a short action-bar message and pauses the coins counter while it is visible. */
    public static void message(ServerPlayer player, Component text) {
        player.sendSystemMessage(text, true);
        Bar bar = BARS.computeIfAbsent(player.getUUID(), k -> new Bar());
        bar.overrideLeft = OVERRIDE_TICKS;
        bar.last = null;
    }

    // ---------------------------------------------------------------- ticking

    public static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            Bar bar = BARS.computeIfAbsent(id, k -> new Bar());

            Component frame = null;
            boolean animating = false;
            State s = STATES.get(id);
            if (s != null) {
                animating = true;
                frame = advance(s);
                if (s.finished) STATES.remove(id);
            } else if (MiniroundConfig.coins && MiniroundConfig.coinBar) {
                frame = idleFrame(p);
            }

            // build competition: " | 29:41" next to the coins (or on its own if the coin bar is off)
            Component timer = BuildComp.timerFor(p);
            if (timer != null) {
                frame = frame == null
                        ? Component.literal("Build time").withStyle(ChatFormatting.GOLD).append(timer)
                        : Component.empty().append(frame).append(timer);
            }

            if (bar.overrideLeft > 0) { // a temporary message owns the bar for now
                bar.overrideLeft--;
                continue;
            }

            if (frame != null) {
                bar.sinceSend++;
                if (!frame.equals(bar.last) || bar.sinceSend >= RESEND_TICKS) {
                    p.sendSystemMessage(frame, true);
                    bar.last = frame;
                    bar.sinceSend = 0;
                }
                bar.idleShown = !animating;
            } else if (bar.idleShown) { // bar was turned off: clear it once
                p.sendSystemMessage(Component.empty(), true);
                bar.idleShown = false;
                bar.last = null;
            }
        }
        BARS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        STATES.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static Component advance(State s) {
        if (s.breakdown != null) {
            Component frame = multiplierFrame(s);
            if (++s.stepAge >= STEP_TICKS) {
                s.stepAge = 0;
                s.step++;
                if (s.step > s.breakdown.factors().size()) { // walkthrough done: start counting
                    s.breakdown = null;
                    s.age = 0;
                }
            }
            return frame;
        }

        s.age++;
        int animAge = Math.max(0, s.age - s.hold);
        double t = Math.min(1.0, animAge / (double) ANIMATE_TICKS);
        s.current = s.from + (s.to - s.from) * ease(t);
        s.finished = t >= 1.0;
        return countingFrame(s);
    }

    // ---------------------------------------------------------------- frames

    private static MutableComponent coinsLabel(int shown, ChatFormatting numberColor) {
        return Component.literal("Coins: ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(String.valueOf(shown)).withStyle(numberColor, ChatFormatting.BOLD));
    }

    private static Component idleFrame(ServerPlayer p) {
        return coinsLabel(Coins.get(p), ChatFormatting.GOLD);
    }

    /** Coins: 0  (+12 - x1.1 x1.5 for 1 win, final life) */
    private static Component multiplierFrame(State s) {
        Multipliers.Breakdown bd = s.breakdown;
        List<Multipliers.Factor> factors = bd.factors();
        int n = factors.size();
        int k = Math.min(s.step, n); // multipliers already applied

        int pending;
        if (k >= n) {
            pending = bd.result();
        } else {
            double running = bd.base();
            for (int i = 0; i < k; i++) running *= factors.get(i).value();
            pending = (int) Math.round(running);
        }

        MutableComponent msg = coinsLabel((int) Math.round(s.from), ChatFormatting.GOLD);
        msg.append(Component.literal("  (").withStyle(ChatFormatting.GREEN));
        boolean showBase = bd.base() > 0 || bd.stolen() <= 0;
        if (showBase) msg.append(Component.literal("+" + pending).withStyle(ChatFormatting.GREEN));
        if (bd.stolen() > 0) { // stolen coins: shown as a second amount, never multiplied
            msg.append(Component.literal((showBase ? " " : "") + "+" + bd.stolen()).withStyle(ChatFormatting.GREEN));
            msg.append(Component.literal(" from " + bd.stolenFrom()).withStyle(ChatFormatting.GRAY));
        }
        if (k < n) {
            StringBuilder values = new StringBuilder();
            StringBuilder labels = new StringBuilder();
            for (int i = k; i < n; i++) {
                if (i > k) {
                    values.append(' ');
                    labels.append(", ");
                }
                values.append('x').append(Fmt.num(factors.get(i).value()));
                labels.append(factors.get(i).label());
            }
            msg.append(Component.literal(" - ").withStyle(ChatFormatting.GRAY));
            msg.append(Component.literal(values.toString()).withStyle(ChatFormatting.YELLOW));
            msg.append(Component.literal(" for " + labels).withStyle(ChatFormatting.GRAY));
        }
        msg.append(Component.literal(")").withStyle(ChatFormatting.GREEN));
        return msg;
    }

    /** Coins: 148  (+2) - the number counting up, with what is still left to add. */
    private static Component countingFrame(State s) {
        int shown = (int) Math.round(s.current);
        int delta = s.to - shown; // amount still remaining; counts down to 0 as the number lands
        ChatFormatting numberColor = s.finished ? ChatFormatting.GOLD
                : (s.to > s.from ? ChatFormatting.GREEN : ChatFormatting.RED);

        MutableComponent msg = coinsLabel(shown, numberColor);
        if (delta != 0) {
            msg.append(Component.literal("  (" + (delta > 0 ? "+" : "") + delta
                            + (s.note != null ? " " + s.note : "") + ")")
                    .withStyle(delta > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        return msg;
    }
}
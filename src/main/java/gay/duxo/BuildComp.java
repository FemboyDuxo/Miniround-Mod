package gay.duxo.miniround;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The build competition (--buildcomp:<minutes>).
 *  - After the kit menu (if there is one) every player gets the Build Competition menu: Compete / Don't Compete.
 *  - One global clock: it starts once everybody has answered (anyone still undecided after 2 minutes counts as
 *    not competing), and nobody can join in later, so every competitor gets exactly the same time.
 *    Competitors see the time left next to
 *    their coins: "Coins: 10 | 29:41", green -> yellow -> red.
 *  - The end: "ends in.." at 0:07, then 3, 2, 1 and the end message, 1.5 seconds apart (the timer slows to match).
 *  - Judges (/build judge) pick the winning team, which shares the prize coins.
 * Timing uses real time, so server lag doesn't change the length.
 */
public final class BuildComp {
    private enum Phase { OFF, PROMPTING, RUNNING, ENDED }

    private static final long PROMPT_TIMEOUT_NANOS = 120_000_000_000L;
    /** Real seconds each shown second takes during the final countdown (3, 2, 1). */
    private static final double SLOW_SECOND = 1.5;
    private static final int SLOW_SECONDS = 3;
    private static final long SLOW_EXTRA_NANOS = (long) ((SLOW_SECOND - 1.0) * SLOW_SECONDS * 1_000_000_000L);
    private static final int GREEN = 0x55FF55;
    private static final int YELLOW = 0xFFFF55;
    private static final int RED = 0xFF5555;

    private static Phase phase = Phase.OFF;
    private static int minutes = 0;
    private static long promptingSince;
    private static long totalNanos;
    private static long endNanos;
    private static int lastSecond;
    private static boolean awarded;

    /** Alive at the start and not answered yet. */
    private static final Set<UUID> PENDING = new HashSet<>();
    private static final Set<UUID> DECIDED = new HashSet<>();
    private static final Set<UUID> COMPETING = new HashSet<>();
    /** Ticks until the menu should be opened for that player. */
    private static final Map<UUID, Integer> PROMPT_IN = new HashMap<>();
    /** Late joiners: ticks until we check whether they still need to be asked. */
    private static final Map<UUID, Integer> JOIN_CHECK = new HashMap<>();

    private BuildComp() {}

    public static boolean isActive() {
        return phase != Phase.OFF;
    }

    public static int minutes() {
        return minutes;
    }

    public static boolean isCompeting(UUID id) {
        return COMPETING.contains(id);
    }

    public static boolean hasDecided(UUID id) {
        return DECIDED.contains(id);
    }

    // ---------------------------------------------------------------- start / stop

    public static void begin(MinecraftServer server, int minutesToBuild) {
        end(server);
        phase = Phase.PROMPTING;
        minutes = minutesToBuild;
        promptingSince = System.nanoTime();

        boolean kitMenu = Round.hasFlag("kits") && !Round.hasFlag("nokit");
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Teams.isAlive(p)) continue;
            PENDING.add(p.getUUID());
            if (!kitMenu) PROMPT_IN.put(p.getUUID(), 2); // with --kits the prompt comes after the kit is chosen
        }
    }

    public static void end(MinecraftServer server) {
        phase = Phase.OFF;
        awarded = false;
        PLACEMENTS.clear();
        SCHEDULE.clear();
        PENDING.clear();
        DECIDED.clear();
        COMPETING.clear();
        PROMPT_IN.clear();
        JOIN_CHECK.clear();
        BuildTeams.reset();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.containerMenu instanceof BuildCompMenu) p.closeContainer();
        }
    }

    // ---------------------------------------------------------------- prompting

    /** Called when a player has chosen their kit: now ask about the competition. */
    public static void onKitDone(ServerPlayer p) {
        if (phase != Phase.PROMPTING || DECIDED.contains(p.getUUID())) return;
        PROMPT_IN.put(p.getUUID(), 2);
    }

    /** A player joined: if they still need to be asked and aren't picking a kit, ask them. */
    public static void onJoin(ServerPlayer p) {
        // Once the clock is running nobody can join in: everybody who competes has had the full time.
        if (phase != Phase.PROMPTING || DECIDED.contains(p.getUUID()) || !Teams.isAlive(p)) return;
        PENDING.add(p.getUUID()); // the clock waits for them too
        JOIN_CHECK.put(p.getUUID(), 30);
    }

    /** The menu was closed with ESC without an answer: ask again. */
    public static void requestPrompt(UUID id) {
        if (phase == Phase.PROMPTING && !DECIDED.contains(id)) PROMPT_IN.put(id, 1);
    }

    public static void decide(ServerPlayer p, boolean compete) {
        UUID id = p.getUUID();
        DECIDED.add(id);
        PENDING.remove(id);
        PROMPT_IN.remove(id);
        if (compete) {
            COMPETING.add(id);
            p.sendSystemMessage(Component.literal("You joined the build competition! Use /build team to make a team.")
                    .withStyle(ChatFormatting.GREEN));
        } else {
            p.sendSystemMessage(Component.literal("You are not competing in the build competition.")
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    // ---------------------------------------------------------------- ticking

    public static void tick(MinecraftServer server) {
        if (phase == Phase.OFF) return;

        runScheduled(); // the results sequence

        tickPrompts(server);

        if (phase == Phase.PROMPTING) {
            boolean timedOut = System.nanoTime() - promptingSince > PROMPT_TIMEOUT_NANOS;
            if (PENDING.isEmpty() || timedOut) {
                if (timedOut) declineUnanswered(server);
                startClock(server); // one start for everybody, so every competitor gets exactly the same time
            }
        }
        if (phase == Phase.RUNNING) tickClock(server);
    }

    /** Anyone who still hasn't answered when the wait runs out is counted as not competing. */
    private static void declineUnanswered(MinecraftServer server) {
        for (UUID id : new HashSet<>(PENDING)) {
            DECIDED.add(id);
            PROMPT_IN.remove(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            p.sendSystemMessage(Component.literal("The build competition has started without you.")
                    .withStyle(ChatFormatting.GRAY));
            if (p.containerMenu instanceof BuildCompMenu) p.closeContainer();
        }
        PENDING.clear();
    }

    private static void tickPrompts(MinecraftServer server) {
        if (phase != Phase.PROMPTING) { // no more questions once the clock runs
            PROMPT_IN.clear();
            JOIN_CHECK.clear();
            return;
        }
        if (!JOIN_CHECK.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = JOIN_CHECK.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Integer> e = it.next();
                int left = e.getValue() - 1;
                if (left > 0) {
                    e.setValue(left);
                    continue;
                }
                it.remove();
                // if they are still picking a kit, the kit menu asks them afterwards
                if (!KitManager.isPending(e.getKey()) && !DECIDED.contains(e.getKey())) PROMPT_IN.put(e.getKey(), 1);
            }
        }

        if (PROMPT_IN.isEmpty()) return;
        java.util.List<ServerPlayer> toOpen = new java.util.ArrayList<>();
        Iterator<Map.Entry<UUID, Integer>> it = PROMPT_IN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> e = it.next();
            int left = e.getValue() - 1;
            if (left > 0) {
                e.setValue(left);
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || DECIDED.contains(e.getKey())) {
                it.remove();
            } else if (p.containerMenu == p.inventoryMenu) {
                it.remove();
                toOpen.add(p);
            } else {
                e.setValue(1); // another menu is open: try again next tick
            }
        }
        for (ServerPlayer p : toOpen) BuildCompMenu.open(p);
    }

    private static void startClock(MinecraftServer server) {
        phase = Phase.RUNNING;
        // The shown timer runs at normal speed until 0:03, then each shown second lasts 1.5 real seconds (3 x 1.5 = 4.5
        // real seconds instead of 3), so the whole thing takes 1.5 seconds longer than the shown minutes.
        totalNanos = minutes * 60L * 1_000_000_000L + SLOW_EXTRA_NANOS;
        endNanos = System.nanoTime() + totalNanos;
        lastSecond = minutes * 60;

        for (UUID id : COMPETING) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) {
                p.sendSystemMessage(Component.literal("The build competition has started! You have " + minutes
                        + " minute" + (minutes == 1 ? "" : "s") + ".").withStyle(ChatFormatting.GREEN));
            }
        }
    }

    private static void tickClock(MinecraftServer server) {
        int remainingSeconds = displaySeconds(endNanos - System.nanoTime());
        if (remainingSeconds == lastSecond) return;

        // fire every second we passed (in case the server lagged past one)
        for (int sec = lastSecond - 1; sec >= remainingSeconds; sec--) countdownEvent(server, sec);
        lastSecond = remainingSeconds;
        if (remainingSeconds <= 0) phase = Phase.ENDED;
    }

    private static int displaySeconds(long remainingNanos) {
        double real = Math.max(0, remainingNanos) / 1_000_000_000.0;
        double slowStart = SLOW_SECONDS * SLOW_SECOND; // 4.5 real seconds left
        double shown = real <= slowStart
                ? real / SLOW_SECOND
                : real - (slowStart - SLOW_SECONDS);   // normal speed, lined up with the slow part
        return (int) Math.ceil(shown);
    }

    // ---------------------------------------------------------------- the end of the competition

    private static void countdownEvent(MinecraftServer server, int secondsLeft) {
        switch (secondsLeft) {
            case 7 -> announce(server, "{color:green,text:\"The Build competition ends in..\"}", "lifeseries:nicelife_nicelist_end");
            case 3 -> announce(server, "{color:green,text:\"3\"}", "lifeseries:nicelife_nicelist_countdown_3");
            case 2 -> announce(server, "{color:yellow,text:\"2\"}", "lifeseries:nicelife_nicelist_countdown_2");
            case 1 -> announce(server, "{color:red,text:\"1\"}", "lifeseries:nicelife_nicelist_countdown_1");
            case 0 -> announce(server, "{color:red,text:\"The build competition has ended...\"}", "lifeseries:nicelife_naughtylist");
            default -> { }
        }
    }

    private static void announce(MinecraftServer server, String titleText, String sound) {
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
        server.getCommands().performPrefixedCommand(src, "title @a title " + titleText);
        server.getCommands().performPrefixedCommand(src,
                "execute as @a at @s run playsound " + sound + " master @s ~ ~ ~ 1 1");
    }

    // ---------------------------------------------------------------- the timer next to the coins

    public static Component timerFor(ServerPlayer p) {
        if (!COMPETING.contains(p.getUUID())) return null;

        int seconds;
        double fraction;
        if (phase == Phase.PROMPTING) {
            seconds = minutes * 60;
            fraction = 1.0;
        } else if (phase == Phase.RUNNING) {
            seconds = displaySeconds(endNanos - System.nanoTime());
            fraction = seconds / (minutes * 60.0);
        } else {
            return null;
        }

        String time = String.format("%d:%02d", seconds / 60, seconds % 60);
        MutableComponent out = Component.literal(" | ").withStyle(ChatFormatting.GRAY);
        out.append(Component.literal(time).withStyle(Style.EMPTY.withColor(colorFor(fraction))));
        return out;
    }

    private static int colorFor(double fraction) {
        double f = Math.max(0, Math.min(1, fraction));
        return f >= 0.5 ? blend(YELLOW, GREEN, (f - 0.5) / 0.5) : blend(RED, YELLOW, f / 0.5);
    }

    private static int blend(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (r << 16) | (g << 8) | bl;
    }

    // ---------------------------------------------------------------- judging and results

    public enum Placement { OTHER, FIRST, LAST }

    private record Timed(long dueNanos, Runnable action) {}

    private static final Map<String, Placement> PLACEMENTS = new HashMap<>();
    private static final java.util.List<Timed> SCHEDULE = new java.util.ArrayList<>();

    private static String key(BuildTeams.Team team) {
        return team.name.toLowerCase(java.util.Locale.ROOT);
    }

    public static Placement placementOf(BuildTeams.Team team) {
        return PLACEMENTS.getOrDefault(key(team), Placement.OTHER);
    }

    public static Placement cyclePlacement(BuildTeams.Team team) {
        Placement next = switch (placementOf(team)) {
            case OTHER -> Placement.FIRST;
            case FIRST -> Placement.LAST;
            case LAST -> Placement.OTHER;
        };
        if (next != Placement.OTHER) PLACEMENTS.replaceAll((k, v) -> v == next ? Placement.OTHER : v);
        PLACEMENTS.put(key(team), next);
        return next;
    }

    public static BuildTeams.Team teamWith(Placement placement) {
        for (var e : PLACEMENTS.entrySet()) {
            if (e.getValue() != placement) continue;
            BuildTeams.Team team = BuildTeams.byKey(e.getKey());
            if (team != null) return team;
        }
        return null;
    }

    private static void schedule(long delaySeconds, Runnable action) {
        SCHEDULE.add(new Timed(System.nanoTime() + delaySeconds * 1_000_000_000L, action));
    }

    private static void runScheduled() {
        if (SCHEDULE.isEmpty()) return;
        long now = System.nanoTime();
        java.util.List<Timed> due = new java.util.ArrayList<>();
        SCHEDULE.removeIf(t -> {
            if (t.dueNanos() > now) return false;
            due.add(t);
            return true;
        });
        for (Timed t : due) t.action().run();
    }

    private static String text(String color, String content) {
        return "{color:" + color + ",text:\"" + content + "\"}";
    }

    private static void showTitle(MinecraftServer server, String titleJson, String subtitleJson, String sound) {
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
        server.getCommands().performPrefixedCommand(src, "title @a subtitle " + (subtitleJson == null ? "{text:\"\"}" : subtitleJson));
        server.getCommands().performPrefixedCommand(src, "title @a title " + titleJson);
        if (sound != null) {
            server.getCommands().performPrefixedCommand(src,
                    "execute as @a at @s run playsound " + sound + " master @s ~ ~ ~ 1 1");
        }
    }


    public static void announceResults(MinecraftServer server, ServerPlayer judge) {
        if (awarded) {
            judge.sendSystemMessage(Component.literal("The results were already announced.").withStyle(ChatFormatting.RED));
            return;
        }
        BuildTeams.Team first = teamWith(Placement.FIRST);
        if (first == null) {
            judge.sendSystemMessage(Component.literal("Choose a first place team first.").withStyle(ChatFormatting.RED));
            return;
        }
        BuildTeams.Team last = teamWith(Placement.LAST);
        awarded = true;

        schedule(0, () -> {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                    "title @a times 10 70 20");
            showTitle(server, text("gold", "The results are in..."), null, "lifeseries:nicelife_vote_result");
        });

        schedule(2, () -> {
            showTitle(server, "{text:\"\"}",
                    text("green", first.name + " has won the building competition"),
                    "lifeseries:nicelife_nicelist_start");
            payWinners(server, first);
        });

        if (last != null && last != first) {
            schedule(7, () -> showTitle(server, text("dark_purple", "One team built horribly"), null,
                    "lifeseries:nicelife_naughtylist"));
            schedule(10, () -> {
                showTitle(server, text("dark_purple", last.name), text("dark_purple", "is on the naughty list"),
                        "lifeseries:nicelife_naughtylist");
                LivesTeams.addNaughty(server, last.members.values());
            });

            // three chat messages explaining it, 2 seconds apart, each with an XP pickup sound
            schedule(10, () -> naughtyNotice(server, last.name, 0));
            schedule(13, () -> naughtyNotice(server, last.name, 1));
            schedule(16, () -> naughtyNotice(server, last.name, 2));
        }
    }


    private static MutableComponent noticePrefix() {
        return Component.literal("[").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("!").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("] ").withStyle(ChatFormatting.GOLD));
    }

    private static Component gray(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    private static void naughtyNotice(MinecraftServer server, String teamName, int step) {
        MutableComponent message = noticePrefix();
        switch (step) {
            case 0 -> message.append(gray("team " + teamName + " all have "))
                    .append(Component.literal("purple names").withStyle(ChatFormatting.DARK_PURPLE))
                    .append(gray("."));
            case 1 -> message.append(gray("Anybody can "))
                    .append(Component.literal("kill").withStyle(ChatFormatting.RED))
                    .append(gray(" them. They can still defend themselves."));
            default -> message.append(gray("They return upon death..."));
        }
        server.getPlayerList().broadcastSystemMessage(message, false);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                "execute as @a at @s run playsound minecraft:entity.experience_orb.pickup master @s ~ ~ ~ 1 1");
    }


    private static void payWinners(MinecraftServer server, BuildTeams.Team team) {
        int total = MiniroundConfig.buildcompWinCoins;
        int builders = team.members.size();
        int share = total / builders;
        int extra = total % builders;

        if (MiniroundConfig.coins && total > 0) {
            Coins.objective(server); // make sure the scoreboard exists
            int i = 0;
            for (var member : team.members.entrySet()) {
                int amount = share + (i++ < extra ? 1 : 0);
                if (amount <= 0) continue;
                ServerPlayer online = server.getPlayerList().getPlayer(member.getKey());
                if (online != null) {
                    Coins.add(online, amount, "build win");
                } else {
                    CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
                    server.getCommands().performPrefixedCommand(src,
                            "scoreboard players add " + member.getValue() + " " + Coins.OBJECTIVE + " " + amount);
                }
            }
        }

        server.getPlayerList().broadcastSystemMessage(
                Component.literal("Team " + team.name + " won the Build Competition!").withStyle(ChatFormatting.GOLD)
                        .append(Component.literal(" (" + String.join(", ", team.members.values()) + ")")
                                .withStyle(ChatFormatting.YELLOW)),
                false);
    }
}
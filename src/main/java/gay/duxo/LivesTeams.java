package gay.duxo.miniround;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Scoreboard teams for lives (lives_6, lives_4, ...) and the purple "Naughty List" team.
 *  - The losing build team is put on the Naughty List (a dark purple team called "Naughty List").
 *  - When a Naughty List player dies, they go back to the team of the lives they have left.
 *  - syncAll() makes sure everybody on a lives_N team is on the team that matches their lives.
 * Lives are read from the Life Series "Lives" scoreboard.
 */
public final class LivesTeams {
    public static final String NAUGHTY = "naughty_list";

    private record Restore(int atTick, int pass) {}

    /** Names currently on the Naughty List (works for offline players too). */
    private static final Set<String> NAUGHTY_NAMES = new LinkedHashSet<>();
    private static final Map<UUID, Restore> RESTORE = new HashMap<>();

    private LivesTeams() {}

    private static void run(MinecraftServer server, String command) {
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
        server.getCommands().performPrefixedCommand(src, command);
    }

    public static boolean isNaughty(ServerPlayer p) {
        return NAUGHTY.equals(Teams.teamOf(p));
    }

    // ---------------------------------------------------------------- naughty list

    private static void ensureNaughtyTeam(MinecraftServer server) {
        run(server, "team add " + NAUGHTY + " \"Naughty List\""); // does nothing if it already exists
        run(server, "team modify " + NAUGHTY + " color dark_purple");
    }

    /** Everybody is put on their lives team first, then these players join the purple Naughty List. */
    public static void addNaughty(MinecraftServer server, Collection<String> names) {
        ensureNaughtyTeam(server);
        syncAll(server);
        for (String name : names) {
            run(server, "team join " + NAUGHTY + " " + name);
            NAUGHTY_NAMES.add(name);
        }
    }

    /** Ends the Naughty List: everybody on it goes back to their lives team. */
    public static void clearNaughty(MinecraftServer server) {
        for (String name : NAUGHTY_NAMES) {
            ServerPlayer p = null;
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (online.getScoreboardName().equalsIgnoreCase(name)) p = online;
            }
            if (p != null) restoreToLivesTeam(server, p);
            else run(server, "team leave " + name); // offline: Life Series puts them on a team when they return
        }
        NAUGHTY_NAMES.clear();
        RESTORE.clear();
    }

    // ---------------------------------------------------------------- lives teams

    /** Moves a Naughty List player to lives_<their lives>. */
    public static void restoreToLivesTeam(MinecraftServer server, ServerPlayer p) {
        if (!isNaughty(p) || !LifeSeries.available(server)) return;
        int lives = Math.max(0, LifeSeries.get(p));
        run(server, "team join lives_" + lives + " " + p.getScoreboardName());
        NAUGHTY_NAMES.remove(p.getScoreboardName());
    }

    /** Anyone on a lives_N team who is on the wrong one for their lives gets moved. */
    public static void syncAll(MinecraftServer server) {
        if (!LifeSeries.available(server)) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String team = Teams.teamOf(p);
            if (team == null || !team.startsWith("lives_")) continue; // watchers, naughty list and teamless players stay
            String expected = "lives_" + Math.max(0, LifeSeries.get(p));
            if (!expected.equals(team)) run(server, "team join " + expected + " " + p.getScoreboardName());
        }
    }

    // ---------------------------------------------------------------- deaths

    /** AFTER_DEATH: a Naughty List player who dies goes back to the team of their lives. */
    public static void onDeath(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof ServerPlayer p) || !isNaughty(p)) return;
        // Life Series may take the life a moment later, so check twice
        RESTORE.put(p.getUUID(), new Restore(p.level().getServer().getTickCount() + 10, 0));
    }

    public static void tick(MinecraftServer server) {
        if (RESTORE.isEmpty()) return;
        int now = server.getTickCount();
        Iterator<Map.Entry<UUID, Restore>> it = RESTORE.entrySet().iterator();
        Map<UUID, Restore> again = new HashMap<>();
        while (it.hasNext()) {
            Map.Entry<UUID, Restore> e = it.next();
            if (now < e.getValue().atTick()) continue;
            it.remove();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) continue;
            restoreToLivesTeam(server, p);
            if (e.getValue().pass() == 0) again.put(e.getKey(), new Restore(now + 50, 1));
        }
        RESTORE.putAll(again);
    }
}
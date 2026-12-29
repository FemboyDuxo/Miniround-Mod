package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Coin multipliers. Automatic ones come from stats and state:
 *   win streak  (x1.2 per streak win), wins (x1.1 per win), final life (x1.5).
 * Ops can add extra manual ones with /miniround multiplier (types: wins, win_streak, final_life, custom).
 * Multipliers only apply when coins are ADDED (kills, /miniround coins add), never to gifts, remove or set.
 */
public final class Multipliers {
    public static final List<String> TYPES = List.of("wins", "win_streak", "final_life", "custom");

    public record Factor(String label, double value) {}

    /**
     * base coins -> list of multipliers -> result (the multiplied reward).
     * stolen = coins taken from a final-kill victim; it is added on top and is never multiplied.
     */
    public record Breakdown(int base, List<Factor> factors, int result, int stolen, String stolenFrom) {}

    private record Entry(String type, double value) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<UUID, List<Entry>> MANUAL = new HashMap<>();

    private Multipliers() {}

    // ---------------------------------------------------------------- calculating

    public static Breakdown compute(ServerPlayer p, int base) {
        List<Factor> factors = new ArrayList<>();

        if (MiniroundConfig.multipliers) {
            int streak = Stats.streak(p);
            if (streak > 0) {
                addFactor(factors, streak + " win streak", Math.pow(MiniroundConfig.multiplierWinStreak, streak));
            }
            int wins = Stats.wins(p);
            if (wins > 0) {
                addFactor(factors, wins + (wins == 1 ? " win" : " wins"), Math.pow(MiniroundConfig.multiplierWin, wins));
            }
            if (Teams.isFinalLife(p)) addFactor(factors, "final life", MiniroundConfig.multiplierFinalLife);

            for (Entry e : MANUAL.getOrDefault(p.getUUID(), List.of())) {
                addFactor(factors, labelFor(e.type()), e.value());
            }
        }

        double total = 1.0;
        for (Factor f : factors) total *= f.value();
        int result = (int) Math.max(0, Math.round(base * total));
        return new Breakdown(base, factors, result, 0, null);
    }

    private static void addFactor(List<Factor> list, String label, double value) {
        if (Math.abs(value - 1.0) < 1e-9) return; // x1 changes nothing, don't show it
        list.add(new Factor(label, value));
    }

    private static String labelFor(String type) {
        return switch (type) {
            case "wins" -> "win bonus";
            case "win_streak" -> "win streak bonus";
            case "final_life" -> "final life bonus";
            default -> "custom multiplier";
        };
    }

    // ---------------------------------------------------------------- manual multipliers

    public static void add(UUID player, String type, double value) {
        addAll(List.of(player), type, value);
    }

    public static void addAll(Collection<UUID> players, String type, double value) {
        for (UUID id : players) {
            MANUAL.computeIfAbsent(id, k -> new ArrayList<>()).add(new Entry(type, value));
        }
        save();
    }

    /** @param value null = remove every multiplier of this type. @return how many were removed. */
    public static int remove(UUID player, String type, Double value) {
        return removeAll(List.of(player), type, value);
    }

    public static int removeAll(Collection<UUID> players, String type, Double value) {
        int removed = 0;
        for (UUID id : players) removed += removeEntries(id, type, value);
        if (removed > 0) save();
        return removed;
    }

    private static int removeEntries(UUID player, String type, Double value) {
        List<Entry> list = MANUAL.get(player);
        if (list == null) return 0;
        int removed = 0;
        Iterator<Entry> it = list.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (!e.type().equals(type)) continue;
            if (value == null) {
                it.remove();
                removed++;
            } else if (Math.abs(e.value() - value) < 1e-4) {
                it.remove();
                removed = 1; // with a value, only remove one matching entry
                break;
            }
        }
        if (list.isEmpty()) MANUAL.remove(player);
        return removed;
    }

    /** Clears every manual multiplier of the given players. @return how many of them had any. */
    public static int reset(Collection<UUID> players) {
        int count = 0;
        for (UUID id : players) {
            if (MANUAL.remove(id) != null) count++;
        }
        if (count > 0) save();
        return count;
    }

    /** Everyone who currently has at least one manual multiplier (online or not). */
    public static Set<UUID> withEntries() {
        return new HashSet<>(MANUAL.keySet());
    }

    /**
     * Everybody the server knows: online players, anyone with a saved multiplier, and every player
     * who has ever joined this world (found through the world's player data files).
     */
    public static Set<UUID> allKnownPlayers(MinecraftServer server) {
        Set<UUID> ids = new HashSet<>(MANUAL.keySet());
        for (ServerPlayer p : server.getPlayerList().getPlayers()) ids.add(p.getUUID());
        try (Stream<Path> files = Files.list(server.getWorldPath(LevelResource.PLAYER_DATA_DIR))) {
            files.forEach(f -> {
                String name = f.getFileName().toString();
                if (!name.endsWith(".dat")) return;
                try {
                    ids.add(UUID.fromString(name.substring(0, name.length() - 4)));
                } catch (IllegalArgumentException ignored) {
                    // not a player file
                }
            });
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.warn("Could not list player data files", e);
        }
        return ids;
    }

    public static List<String> describeManual(UUID player) {
        List<String> out = new ArrayList<>();
        for (Entry e : MANUAL.getOrDefault(player, List.of())) {
            out.add(e.type() + " x" + Fmt.num(e.value()));
        }
        return out;
    }

    // ---------------------------------------------------------------- saving

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("multipliers.json");
    }

    public static void load(MinecraftServer server) {
        MANUAL.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            for (String key : root.keySet()) {
                List<Entry> list = new ArrayList<>();
                for (var el : root.getAsJsonArray(key)) {
                    JsonObject o = el.getAsJsonObject();
                    list.add(new Entry(o.get("type").getAsString(), o.get("value").getAsDouble()));
                }
                MANUAL.put(UUID.fromString(key), list);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load multipliers.json", e);
        }
    }

    public static void save(MinecraftServer server) {
        save();
    }

    private static void save() {
        JsonObject root = new JsonObject();
        for (var entry : MANUAL.entrySet()) {
            JsonArray arr = new JsonArray();
            for (Entry e : entry.getValue()) {
                JsonObject o = new JsonObject();
                o.addProperty("type", e.type());
                o.addProperty("value", e.value());
                arr.add(o);
            }
            root.add(entry.getKey().toString(), arr);
        }
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(root, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save multipliers.json", e);
        }
    }
}
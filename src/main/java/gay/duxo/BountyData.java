package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/** All active bounties (one per target; new bounties on the same target stack). */
public final class BountyData {
    public static final class Bounty {
        public final UUID target;
        public String name;
        public int coins;
        public int lives;

        Bounty(UUID target, String name, int coins, int lives) {
            this.target = target;
            this.name = name;
            this.coins = coins;
            this.lives = lives;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Map<UUID, Bounty> map = new LinkedHashMap<>();

    public List<Bounty> all() {
        return new ArrayList<>(map.values());
    }

    public Bounty get(UUID target) {
        return map.get(target);
    }

    public void add(UUID target, String name, int coins, int lives) {
        Bounty b = map.get(target);
        if (b == null) {
            map.put(target, new Bounty(target, name, coins, lives));
        } else {
            b.name = name;
            b.coins += coins;
            b.lives += lives;
        }
    }

    public Bounty remove(UUID target) {
        return map.remove(target);
    }

    /** Removes by (case-insensitive) player name. */
    public Bounty removeByName(String name) {
        for (Bounty b : map.values()) {
            if (b.name.equalsIgnoreCase(name)) {
                map.remove(b.target);
                return b;
            }
        }
        return null;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("bounties.json");
    }

    public void load() {
        map.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            JsonArray arr = GSON.fromJson(r, JsonArray.class);
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                UUID id = UUID.fromString(o.get("target").getAsString());
                map.put(id, new Bounty(id, o.get("name").getAsString(),
                        o.get("coins").getAsInt(), o.get("lives").getAsInt()));
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load bounties.json", e);
        }
    }

    public void save() {
        JsonArray arr = new JsonArray();
        for (Bounty b : map.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("target", b.target.toString());
            o.addProperty("name", b.name);
            o.addProperty("coins", b.coins);
            o.addProperty("lives", b.lives);
            arr.add(o);
        }
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(arr, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save bounties.json", e);
        }
    }
}
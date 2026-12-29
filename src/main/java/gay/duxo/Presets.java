package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;

/**
 * Presets: a snapshot of every /miniround config setting plus the kits, the rules chest and the shop,
 * stored as config/miniround-presets/<name>.json.
 * (Bounties and custom multipliers are live game data, so presets don't include them.)
 */
public final class Presets {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private Presets() {}

    public static boolean isValidName(String name) {
        return VALID_NAME.matcher(name).matches();
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround-presets");
    }

    private static Path file(String name) {
        return dir().resolve(name + ".json");
    }

    public static boolean exists(String name) {
        return isValidName(name) && Files.exists(file(name));
    }

    /** Names of all saved presets, sorted. */
    public static List<String> names() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir())) return out;
        try (Stream<Path> files = Files.list(dir())) {
            files.forEach(f -> {
                String n = f.getFileName().toString();
                if (n.endsWith(".json")) out.add(n.substring(0, n.length() - 5));
            });
        } catch (IOException e) {
            FracturedMinirounds.LOGGER.warn("Could not list presets", e);
        }
        Collections.sort(out);
        return out;
    }

    /** What a preset contained / what applying it changed. */
    public record Result(int settings, int kits, int ruleItems, int shopItems) {}

    /**
     * Saves the current settings, kits, rules and shop as a new preset:
     * { "settings": {...}, "kits": [...], "rules": [...], "shop": [...] }
     */
    public static Result create(String name, MinecraftServer server) throws IOException {
        JsonObject root = new JsonObject();
        root.add("settings", MiniroundConfig.toJson());
        root.add("kits", FracturedMinirounds.KITS.toJson(server));
        root.add("rules", FracturedMinirounds.RULES.toJson(server));
        root.add("shop", FracturedMinirounds.SHOP.toJson(server));

        Files.createDirectories(dir());
        try (Writer w = Files.newBufferedWriter(file(name))) {
            GSON.toJson(root, w);
        }
        return new Result(MiniroundConfig.SETTINGS.size(), FracturedMinirounds.KITS.size(),
                FracturedMinirounds.RULES.size(), FracturedMinirounds.SHOP.size());
    }

    /**
     * Switches settings, kits, rules and shop to the preset's. Kits, rules and shop are replaced completely;
     * a part the preset doesn't have (e.g. an older preset) is left as it is.
     */
    public static Result apply(String name, MinecraftServer server) throws IOException {
        JsonObject root;
        try (Reader r = Files.newBufferedReader(file(name))) {
            root = GSON.fromJson(r, JsonObject.class);
        }

        // Old presets were just the settings object, without the "settings" wrapper.
        JsonObject settings = root.has("settings") ? root.getAsJsonObject("settings") : root;
        int applied = MiniroundConfig.applyJson(settings);
        MiniroundConfig.save();

        if (root.has("kits")) {
            FracturedMinirounds.KITS.fromJson(server, root.getAsJsonArray("kits"));
            FracturedMinirounds.KITS.save(server);
        }
        if (root.has("rules")) {
            FracturedMinirounds.RULES.fromJson(server, root.getAsJsonArray("rules"));
            FracturedMinirounds.RULES.save(server);
        }
        if (root.has("shop")) {
            FracturedMinirounds.SHOP.fromJson(server, root.getAsJsonArray("shop"));
            FracturedMinirounds.SHOP.save(server);
        }
        return new Result(applied, FracturedMinirounds.KITS.size(), FracturedMinirounds.RULES.size(),
                FracturedMinirounds.SHOP.size());
    }

    public static boolean remove(String name) throws IOException {
        return Files.deleteIfExists(file(name));
    }
}
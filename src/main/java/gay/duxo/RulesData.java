package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/** The items inside the /rules chest, by slot. Saved to config/miniround/rules.json */
public final class RulesData {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final TreeMap<Integer, ItemStack> items = new TreeMap<>();

    public ItemStack get(int slot) {
        return items.get(slot);
    }

    public void put(int slot, ItemStack stack) {
        items.put(slot, stack.copy());
    }

    public void remove(int slot) {
        items.remove(slot);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("rules.json");
    }

    private static RegistryOps<JsonElement> ops(MinecraftServer server) {
        return server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    public void load(MinecraftServer server) {
        items.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        RegistryOps<JsonElement> ops = ops(server);
        try (Reader r = Files.newBufferedReader(f)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            for (JsonElement el : root.getAsJsonArray("items")) {
                JsonObject o = el.getAsJsonObject();
                int slot = o.get("slot").getAsInt();
                ItemStack.CODEC.parse(ops, o.get("item"))
                        .resultOrPartial(err -> FracturedMinirounds.LOGGER.warn("Bad rules item at {}: {}", slot, err))
                        .ifPresent(stack -> items.put(slot, stack));
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load rules.json", e);
        }
    }

    public void save(MinecraftServer server) {
        RegistryOps<JsonElement> ops = ops(server);
        JsonArray arr = new JsonArray();
        try {
            for (var e : items.entrySet()) {
                JsonObject o = new JsonObject();
                o.addProperty("slot", e.getKey());
                o.add("item", ItemStack.CODEC.encodeStart(ops, e.getValue()).getOrThrow());
                arr.add(o);
            }
            JsonObject root = new JsonObject();
            root.add("items", arr);
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(root, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save rules.json", e);
        }
    }

    public int size() {
        return items.size();
    }

    /** All rule items as a JSON array (used by presets). */
    public JsonArray toJson(MinecraftServer server) {
        RegistryOps<JsonElement> ops = ops(server);
        JsonArray arr = new JsonArray();
        for (var e : items.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("slot", e.getKey());
            o.add("item", ItemStack.CODEC.encodeStart(ops, e.getValue()).getOrThrow());
            arr.add(o);
        }
        return arr;
    }

    /** Replaces every rule item with the ones in the array (used by presets). */
    public void fromJson(MinecraftServer server, JsonArray arr) {
        items.clear();
        RegistryOps<JsonElement> ops = ops(server);
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            int slot = o.get("slot").getAsInt();
            ItemStack.CODEC.parse(ops, o.get("item"))
                    .resultOrPartial(err -> FracturedMinirounds.LOGGER.warn("Bad rules item at {}: {}", slot, err))
                    .ifPresent(stack -> items.put(slot, stack));
        }
    }
}
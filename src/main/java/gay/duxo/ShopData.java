package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The shop's contents, keyed by absolute slot index (page * 21 + position). Saved to config/miniround/shop.json */
public final class ShopData {
    public record Entry(ItemStack stack, int price) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final TreeMap<Integer, Entry> entries = new TreeMap<>();

    public Entry get(int index) {
        return entries.get(index);
    }

    public void put(int index, ItemStack stack, int price) {
        entries.put(index, new Entry(stack.copy(), price));
    }

    public void remove(int index) {
        entries.remove(index);
    }

    /** Highest used index, or -1 if empty. */
    public int lastIndex() {
        return entries.isEmpty() ? -1 : entries.lastKey();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("shop.json");
    }

    private static RegistryOps<JsonElement> ops(MinecraftServer server) {
        HolderLookup.Provider registries = server.registryAccess();
        return registries.createSerializationContext(JsonOps.INSTANCE);
    }

    public void load(MinecraftServer server) {
        entries.clear();
        Path f = file();
        if (!Files.exists(f)) {
            // First run: seed with the golden apple from the example.
            put(0, new ItemStack(Items.GOLDEN_APPLE), 10);
            save(server);
            return;
        }
        RegistryOps<JsonElement> ops = ops(server);
        try (Reader r = Files.newBufferedReader(f)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            JsonArray arr = root.getAsJsonArray("entries");
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                int index = o.get("index").getAsInt();
                int price = o.get("price").getAsInt();
                ItemStack.CODEC.parse(ops, o.get("item"))
                        .resultOrPartial(err -> FracturedMinirounds.LOGGER.warn("Bad shop item at {}: {}", index, err))
                        .ifPresent(stack -> entries.put(index, new Entry(stack, price)));
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load shop.json", e);
        }
    }

    public void save(MinecraftServer server) {
        RegistryOps<JsonElement> ops = ops(server);
        JsonArray arr = new JsonArray();
        try {
            for (var e : entries.entrySet()) {
                JsonObject o = new JsonObject();
                o.addProperty("index", e.getKey());
                o.addProperty("price", e.getValue().price());
                o.add("item", ItemStack.CODEC.encodeStart(ops, e.getValue().stack()).getOrThrow());
                arr.add(o);
            }
            JsonObject root = new JsonObject();
            root.add("entries", arr);
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(root, w);
            }
        } catch (IOException | RuntimeException e) {
            FracturedMinirounds.LOGGER.error("Failed to save shop.json", e);
        }
    }

    public int size() {
        return entries.size();
    }

    /** All shop entries as a JSON array (used by presets). */
    public JsonArray toJson(MinecraftServer server) {
        RegistryOps<JsonElement> ops = ops(server);
        JsonArray arr = new JsonArray();
        for (var e : entries.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("index", e.getKey());
            o.addProperty("price", e.getValue().price());
            o.add("item", ItemStack.CODEC.encodeStart(ops, e.getValue().stack()).getOrThrow());
            arr.add(o);
        }
        return arr;
    }

    /** Replaces the whole shop with the entries in the array (used by presets). */
    public void fromJson(MinecraftServer server, JsonArray arr) {
        entries.clear();
        RegistryOps<JsonElement> ops = ops(server);
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            int index = o.get("index").getAsInt();
            int price = o.get("price").getAsInt();
            ItemStack.CODEC.parse(ops, o.get("item"))
                    .resultOrPartial(err -> FracturedMinirounds.LOGGER.warn("Bad shop item at {}: {}", index, err))
                    .ifPresent(stack -> entries.put(index, new Entry(stack, price)));
        }
    }
}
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/**
 * The kits: index 0-6 -> a Kit. Saved to config/miniround/kits.json
 * Old kits.json files (kits stored as shulker boxes) are converted automatically when loaded.
 */
public final class KitData {
    public static final int MAX_KITS = 7;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final TreeMap<Integer, Kit> kits = new TreeMap<>();

    public Kit get(int index) {
        return kits.get(index);
    }

    public void put(int index, Kit kit) {
        kits.put(index, kit.copy());
    }

    public void remove(int index) {
        kits.remove(index);
    }

    public boolean isEmpty() {
        return kits.isEmpty();
    }

    public int size() {
        return kits.size();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("kits.json");
    }

    private static RegistryOps<JsonElement> ops(MinecraftServer server) {
        return server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    // ---------------------------------------------------------------- file

    public void load(MinecraftServer server) {
        kits.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            fromJson(server, root.getAsJsonArray("kits"));
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load kits.json", e);
        }
    }

    public void save(MinecraftServer server) {
        try {
            JsonObject root = new JsonObject();
            root.add("kits", toJson(server));
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(root, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save kits.json", e);
        }
    }

    // ---------------------------------------------------------------- json (also used by presets)

    public JsonArray toJson(MinecraftServer server) {
        RegistryOps<JsonElement> ops = ops(server);
        JsonArray arr = new JsonArray();
        for (var e : kits.entrySet()) {
            Kit kit = e.getValue();
            JsonObject o = new JsonObject();
            o.addProperty("index", e.getKey());
            if (!kit.icon.isEmpty()) o.add("icon", encode(ops, kit.icon));
            if (!kit.offhand.isEmpty()) o.add("offhand", encode(ops, kit.offhand));
            o.add("armor", stacksToJson(ops, kit.armor));
            o.add("items", stacksToJson(ops, kit.items));
            arr.add(o);
        }
        return arr;
    }

    /** Replaces every kit with the ones in the array. */
    public void fromJson(MinecraftServer server, JsonArray arr) {
        kits.clear();
        if (arr == null) return;
        RegistryOps<JsonElement> ops = ops(server);
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            int index = o.get("index").getAsInt();
            boolean legacy = o.has("item") && !o.has("items") && !o.has("armor");
            kits.put(index, legacy ? fromShulker(ops, o) : parseKit(ops, o));
        }
    }

    private static JsonElement encode(RegistryOps<JsonElement> ops, ItemStack stack) {
        return ItemStack.CODEC.encodeStart(ops, stack).getOrThrow();
    }

    private static ItemStack decode(RegistryOps<JsonElement> ops, JsonElement el) {
        return ItemStack.CODEC.parse(ops, el)
                .resultOrPartial(err -> FracturedMinirounds.LOGGER.warn("Bad kit item: {}", err))
                .orElse(ItemStack.EMPTY);
    }

    private static JsonArray stacksToJson(RegistryOps<JsonElement> ops, ItemStack[] stacks) {
        JsonArray arr = new JsonArray();
        for (int i = 0; i < stacks.length; i++) {
            if (stacks[i].isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("slot", i);
            o.add("item", encode(ops, stacks[i]));
            arr.add(o);
        }
        return arr;
    }

    private static void readStacks(RegistryOps<JsonElement> ops, JsonArray arr, ItemStack[] out) {
        if (arr == null) return;
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            int slot = o.get("slot").getAsInt();
            if (slot >= 0 && slot < out.length) out[slot] = decode(ops, o.get("item"));
        }
    }

    private static Kit parseKit(RegistryOps<JsonElement> ops, JsonObject o) {
        Kit kit = new Kit();
        if (o.has("icon")) kit.icon = decode(ops, o.get("icon"));
        if (o.has("offhand")) kit.offhand = decode(ops, o.get("offhand"));
        readStacks(ops, o.getAsJsonArray("armor"), kit.armor);
        readStacks(ops, o.getAsJsonArray("items"), kit.items);
        return kit;
    }

    /** Old format: the kit was a shulker box. Its contents become the kit, the box itself the icon. */
    private static Kit fromShulker(RegistryOps<JsonElement> ops, JsonObject o) {
        Kit kit = new Kit();
        ItemStack box = decode(ops, o.get("item"));
        if (box.isEmpty()) return kit;

        try {
            JsonElement el = encode(ops, box);
            JsonObject components = el.getAsJsonObject().getAsJsonObject("components");
            if (components != null && components.has("minecraft:container")) {
                for (JsonElement slotEl : components.getAsJsonArray("minecraft:container")) {
                    JsonObject s = slotEl.getAsJsonObject();
                    int slot = s.get("slot").getAsInt();
                    ItemStack stack = decode(ops, s.get("item"));
                    if (stack.isEmpty()) continue;

                    String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                    int armorSlot = id.endsWith("_helmet") ? 0
                            : (id.endsWith("_chestplate") || id.equals("elytra")) ? 1
                            : id.endsWith("_leggings") ? 2
                            : id.endsWith("_boots") ? 3 : -1;
                    if (armorSlot >= 0 && kit.armor[armorSlot].isEmpty()) kit.armor[armorSlot] = stack;
                    else if (id.equals("shield") && kit.offhand.isEmpty()) kit.offhand = stack;
                    else if (slot >= 0 && slot < 27) kit.items[slot] = stack;
                }
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.warn("Could not convert an old shulker-box kit", e);
        }

        ItemStack icon = box.copy();
        icon.setCount(1);
        icon.remove(DataComponents.CONTAINER);
        kit.icon = icon;
        return kit;
    }
}
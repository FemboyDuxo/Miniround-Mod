package gay.duxo.miniround;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Kits for a round. With --kits every player picks one; without it everybody gets the kit in slot 1.
 * Either way, players who join after /miniround start are handled too.
 */
public final class KitManager {
    /** Players who must still confirm a kit (the menu keeps coming back for them). */
    private static final Set<UUID> PENDING = new HashSet<>();
    /** Players who already confirmed a kit this round. */
    private static final Set<UUID> DONE = new HashSet<>();
    private static final Map<UUID, Integer> SELECTED = new HashMap<>();
    /** Players whose menu should be (re)opened, with ticks left to wait. */
    private static final Map<UUID, Integer> REOPEN = new HashMap<>();
    /** Players waiting (with a tick countdown) to receive the default kit. */
    private static final Map<UUID, Integer> GIVE_DEFAULT = new HashMap<>();

    private enum Mode { OFF, SELECT, DEFAULT }

    private static Mode mode = Mode.OFF;

    private KitManager() {}

    // ---------------------------------------------------------------- session

    private static void clearState() {
        PENDING.clear();
        DONE.clear();
        SELECTED.clear();
        REOPEN.clear();
        GIVE_DEFAULT.clear();
    }

    /**
     * Called by /miniround start.
     * @param select true for --kits (everyone picks), false = everyone gets the kit in slot 1.
     */
    public static void begin(MinecraftServer server, boolean select) {
        end(server);
        mode = select ? Mode.SELECT : Mode.DEFAULT;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Teams.isAlive(p)) continue;
            if (select) {
                PENDING.add(p.getUUID());
                REOPEN.put(p.getUUID(), 1);
            } else {
                giveDefault(p);
            }
        }
    }

    public static void end(MinecraftServer server) {
        mode = Mode.OFF;
        clearState();
        // Close selection menus that are still open (edit-mode menus are left alone).
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.containerMenu instanceof KitMenu menu && !menu.isEditing()) p.closeContainer();
        }
    }

    /** Hands out the kit in the first slot (nothing happens if that slot is empty). */
    private static void giveDefault(ServerPlayer p) {
        DONE.add(p.getUUID());
        Kit kit = FracturedMinirounds.KITS.get(0);
        if (kit != null) give(p, kit);
    }

    public static boolean isPending(UUID id) {
        return PENDING.contains(id);
    }

    public static Integer selected(UUID id) {
        return SELECTED.get(id);
    }

    public static void select(UUID id, int kit) {
        SELECTED.put(id, kit);
    }

    public static void markDone(UUID id) {
        PENDING.remove(id);
        DONE.add(id);
        REOPEN.remove(id);
    }

    /** Makes one player pick a kit right now, outside of a round (used when reviving). */
    public static void beginSingle(ServerPlayer p) {
        UUID id = p.getUUID();
        DONE.remove(id);
        SELECTED.remove(id);
        PENDING.add(id);
        REOPEN.put(id, 1);
    }

    /** Stops asking a single player to pick a kit and closes their menu. */
    public static void cancelSingle(MinecraftServer server, UUID id) {
        PENDING.remove(id);
        REOPEN.remove(id);
        SELECTED.remove(id);
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null && p.containerMenu instanceof KitMenu menu && !menu.isEditing()) p.closeContainer();
    }

    /** Called when a selection menu was closed (ESC): bring it back next tick if they still have to pick. */
    public static void requestReopen(UUID id) {
        if (PENDING.contains(id)) REOPEN.put(id, 1);
    }

    /** A player who joins after /miniround start gets the kit menu (--kits) or the default kit. */
    public static void onJoin(ServerPlayer p) {
        if (mode == Mode.OFF || DONE.contains(p.getUUID()) || !Teams.isAlive(p)) return;
        if (mode == Mode.SELECT) {
            PENDING.add(p.getUUID());
            REOPEN.put(p.getUUID(), 20); // give the client a second to finish loading
        } else {
            GIVE_DEFAULT.put(p.getUUID(), 20);
        }
    }

    public static void tick(MinecraftServer server) {
        if (!GIVE_DEFAULT.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = GIVE_DEFAULT.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Integer> e = it.next();
                int left = e.getValue() - 1;
                if (left > 0) {
                    e.setValue(left);
                    continue;
                }
                it.remove();
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                if (p != null && mode == Mode.DEFAULT && !DONE.contains(e.getKey())) giveDefault(p);
            }
        }

        if (REOPEN.isEmpty()) return;
        Iterator<Map.Entry<UUID, Integer>> it = REOPEN.entrySet().iterator();
        List<ServerPlayer> toOpen = new ArrayList<>();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> e = it.next();
            int left = e.getValue() - 1;
            if (left > 0) {
                e.setValue(left);
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || !PENDING.contains(e.getKey())) {
                it.remove();
            } else if (p.containerMenu == p.inventoryMenu) { // don't interrupt another open container
                it.remove();
                toOpen.add(p);
            } else {
                e.setValue(1); // try again next tick
            }
        }
        for (ServerPlayer p : toOpen) KitMenu.open(p, false);
    }

    // ---------------------------------------------------------------- giving

    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public static void give(ServerPlayer p, Kit kit) {
        MinecraftServer server = p.level().getServer();

        if (MiniroundConfig.kitClearInventory) {
            CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
            server.getCommands().performPrefixedCommand(src, "clear " + p.getScoreboardName());
        }

        // Armor goes on if that slot is free, otherwise into the inventory.
        for (int i = 0; i < Kit.ARMOR_SLOTS; i++) {
            if (kit.armor[i].isEmpty()) continue;
            ItemStack stack = kit.armor[i].copy();
            if (p.getItemBySlot(ARMOR[i]).isEmpty()) p.setItemSlot(ARMOR[i], stack);
            else giveStack(p, stack);
        }

        // Offhand: same rule as armor.
        if (!kit.offhand.isEmpty()) {
            ItemStack stack = kit.offhand.copy();
            if (p.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty()) p.setItemSlot(EquipmentSlot.OFFHAND, stack);
            else giveStack(p, stack);
        }

        // Hotbar and inventory keep their exact slots; a taken slot falls back to the next free one.
        Inventory inv = p.getInventory();
        for (int i = 0; i < Kit.INVENTORY_SLOTS; i++) {
            if (kit.items[i].isEmpty()) continue;
            ItemStack stack = kit.items[i].copy();
            if (inv.getItem(i).isEmpty()) inv.setItem(i, stack);
            else giveStack(p, stack);
        }
    }

    static void giveStack(ServerPlayer p, ItemStack stack) {
        p.getInventory().add(stack);
        if (!stack.isEmpty()) { // inventory full -> drop at feet
            p.level().addFreshEntity(new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), stack));
        }
    }

    static Identifier id(String path) {
        return Identifier.withDefaultNamespace(path);
    }
}
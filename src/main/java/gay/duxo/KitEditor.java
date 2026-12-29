package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Unsaved kit edits ("drafts"), one per admin. A draft survives closing the menu with ESC;
 * /kr brings the Kit Customisation screen back with everything still in it.
 * A draft ends when it is discarded (red wool) or confirmed (lime wool in Kit Settings).
 * Drafts live in memory only, so they are lost when the server restarts.
 */
public final class KitEditor {
    public static final class Draft {
        public final int index;
        public final Kit kit;
        /** What the kit looked like when editing started (used to work out what to refund on Discard). */
        final Kit baseline;

        Draft(int index, Kit kit, Kit baseline) {
            this.index = index;
            this.kit = kit;
            this.baseline = baseline;
        }
    }

    private static final Map<UUID, Draft> DRAFTS = new HashMap<>();
    /** Admins whose Kit Customisation screen should reopen, with ticks to wait. */
    private static final Map<UUID, Integer> REOPEN = new HashMap<>();

    private KitEditor() {}

    public static Draft get(UUID id) {
        return DRAFTS.get(id);
    }

    /**
     * Starts editing kit {@code index} (a copy of the saved kit, or an empty one), or resumes the
     * draft if it is for the same kit.
     * @return null if the admin already has an unsaved draft of a DIFFERENT kit
     */
    public static Draft start(ServerPlayer p, int index) {
        Draft existing = DRAFTS.get(p.getUUID());
        if (existing != null) return existing.index == index ? existing : null;

        Kit saved = FracturedMinirounds.KITS.get(index);
        Draft draft = new Draft(index, saved == null ? new Kit() : saved.copy(), saved == null ? new Kit() : saved.copy());
        DRAFTS.put(p.getUUID(), draft);
        return draft;
    }

    public static void discard(UUID id) {
        DRAFTS.remove(id);
        REOPEN.remove(id);
    }

    /**
     * Discard: ends the draft and gives back to the admin every item that was put into it
     * (everything that wasn't already in the saved kit), so nothing is lost.
     */
    public static void discardAndRefund(ServerPlayer p) {
        Draft draft = DRAFTS.remove(p.getUUID());
        REOPEN.remove(p.getUUID());
        if (draft == null) return;

        List<ItemStack> extra = new ArrayList<>();
        for (ItemStack s : draft.kit.allItems()) extra.add(s.copy());
        if (!draft.kit.icon.isEmpty()) extra.add(draft.kit.icon.copy());

        List<ItemStack> original = new ArrayList<>(draft.baseline.allItems());
        if (!draft.baseline.icon.isEmpty()) original.add(draft.baseline.icon);
        for (ItemStack base : original) { // take away what was already part of the saved kit
            int need = base.getCount();
            Iterator<ItemStack> it = extra.iterator();
            while (it.hasNext() && need > 0) {
                ItemStack e = it.next();
                if (!ItemStack.isSameItemSameComponents(e, base)) continue;
                int take = Math.min(need, e.getCount());
                e.shrink(take);
                need -= take;
                if (e.isEmpty()) it.remove();
            }
        }
        for (ItemStack e : extra) KitManager.giveStack(p, e);
    }

    /** Writes the draft into the real kit list and ends it. */
    public static void save(ServerPlayer p, Draft draft) {
        FracturedMinirounds.KITS.put(draft.index, draft.kit);
        FracturedMinirounds.KITS.save(p.level().getServer());
        discard(p.getUUID());
    }

    /** /kr: reopen the Kit Customisation screen. @return false if there is no draft */
    public static boolean restore(ServerPlayer p) {
        Draft draft = DRAFTS.get(p.getUUID());
        if (draft == null) return false;
        KitCustomMenu.open(p, draft);
        return true;
    }

    /** Called when the Kit Settings screen is closed with ESC: go back to the customisation screen. */
    public static void requestReopen(UUID id) {
        if (DRAFTS.containsKey(id)) REOPEN.put(id, 1);
    }

    public static void tick(MinecraftServer server) {
        if (REOPEN.isEmpty()) return;
        List<ServerPlayer> toOpen = new ArrayList<>();
        Iterator<Map.Entry<UUID, Integer>> it = REOPEN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> e = it.next();
            int left = e.getValue() - 1;
            if (left > 0) {
                e.setValue(left);
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || !DRAFTS.containsKey(e.getKey())) {
                it.remove();
            } else if (p.containerMenu == p.inventoryMenu) {
                it.remove();
                toOpen.add(p);
            } else {
                e.setValue(1); // another container is open: try again next tick
            }
        }
        for (ServerPlayer p : toOpen) restore(p);
    }
}
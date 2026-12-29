package gay.duxo.miniround;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * "Kit Customisation" (6 rows) - where an admin builds a kit. Apart from the buttons it behaves
 * exactly like a chest: pick items up, place them, split stacks, shift-click, drag, number keys, double-click.
 *   row 1:  [Discard] [ ] [Armor label] [helmet] [chestplate] [leggings] [boots] [offhand] [Kit Settings anvil]
 *   rows 2-4: the main inventory (27 slots)
 *   row 5:  separator
 *   row 6:  the hotbar
 * ESC keeps your draft: /kr brings this screen back. Discard gives back the items you put in.
 */
public final class KitCustomMenu extends Gui {
    private static final int SLOT_DISCARD = 0;
    private static final int SLOT_ARMOR_LABEL = 2;
    private static final int SLOT_OFFHAND = 7;
    private static final int SLOT_SETTINGS = 8;

    private final KitEditor.Draft draft;

    public static void open(ServerPlayer player, KitEditor.Draft draft) {
        openGui(player, "Kit Customisation", (id, inv) -> new KitCustomMenu(id, inv, player, draft));
    }

    private KitCustomMenu(int id, Inventory inv, ServerPlayer viewer, KitEditor.Draft draft) {
        super(id, inv, viewer, 6);
        this.draft = draft;
        lockSlotsExcept(slot -> slot == SLOT_OFFHAND || armorIndex(slot) >= 0 || itemIndex(slot) >= 0); // buttons + filler stay put
        draw();
    }

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /** Chest slot -> armor index (0 helmet .. 3 boots), or -1. */
    private static int armorIndex(int slot) {
        return slot >= 3 && slot <= 6 ? slot - 3 : -1;
    }

    /** Chest slot -> kit item index (0-8 hotbar, 9-35 main), or -1. */
    private static int itemIndex(int slot) {
        if (slot >= 9 && slot <= 35) return slot;       // rows 2-4: main inventory
        if (slot >= 45 && slot <= 53) return slot - 45; // row 6: hotbar
        return -1;
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack dark = filler(pane("gray"));
        for (int i = 0; i < 54; i++) c.setItem(i, ItemStack.EMPTY);

        c.setItem(SLOT_DISCARD, named(item("red_wool"),
                line("Discard", ChatFormatting.RED),
                line("Throw away your changes to this kit", ChatFormatting.GRAY)));
        c.setItem(1, dark.copy());
        c.setItem(SLOT_ARMOR_LABEL, named(item("armor_stand"),
                line("Armor", ChatFormatting.GOLD),
                line("Helmet, chestplate, leggings, boots", ChatFormatting.GRAY)));
        c.setItem(SLOT_SETTINGS, named(item("anvil"),
                line("Kit Settings", ChatFormatting.YELLOW),
                line("Set the kit icon and save the kit", ChatFormatting.GRAY)));
        for (int i = 36; i <= 44; i++) c.setItem(i, dark.copy());

        for (int a = 0; a < Kit.ARMOR_SLOTS; a++) c.setItem(3 + a, draft.kit.armor[a].copy());
        c.setItem(SLOT_OFFHAND, draft.kit.offhand.copy());
        for (int s = 9; s <= 35; s++) c.setItem(s, draft.kit.items[s].copy());
        for (int h = 0; h < 9; h++) c.setItem(45 + h, draft.kit.items[h].copy());
    }

    /** Copies what is in the editable slots into the draft. */
    private void syncDraft() {
        Container c = getContainer();
        for (int a = 0; a < Kit.ARMOR_SLOTS; a++) draft.kit.armor[a] = c.getItem(3 + a).copy();
        draft.kit.offhand = c.getItem(SLOT_OFFHAND).copy();
        for (int s = 9; s <= 35; s++) draft.kit.items[s] = c.getItem(s).copy();
        for (int h = 0; h < 9; h++) draft.kit.items[h] = c.getItem(45 + h).copy();
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput type, Player player) {
        if (!isOp()) {
            switched = true;
            viewer.closeContainer();
            return;
        }

        // The two buttons are handled here; every other click is normal chest behaviour.
        if (slotId == SLOT_DISCARD || slotId == SLOT_SETTINGS) {
            if (!plain(type)) {
                sendAllDataToRemote();
                return;
            }
            syncDraft();
            switched = true;
            if (slotId == SLOT_DISCARD) {
                KitEditor.discardAndRefund(viewer);
                KitMenu.open(viewer, true);
            } else {
                KitSettingsMenu.open(viewer, draft);
            }
            return;
        }

        vanillaClick(slotId, button, type, player);
        syncDraft();
    }

    /** Shift-click: kit -> your inventory, your inventory -> the kit (never into the buttons). */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int chestSize = 54;
        if (index < chestSize) {
            if (!this.moveItemStackTo(stack, chestSize, this.slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!this.moveItemStackTo(stack, 0, chestSize, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        // clicks are handled in clicked()
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        syncDraft(); // keep whatever is in the chest, even if it was closed with ESC
    }
}
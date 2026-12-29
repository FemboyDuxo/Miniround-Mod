package gay.duxo.miniround;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * "Kit Settings" (3 rows). For now the only setting is the kit icon:
 * the paper labels the slot below it, put an item in that slot (it behaves like a chest slot),
 * then Confirm. Confirm saves the whole kit. ESC goes back to the Kit Customisation screen.
 */
public final class KitSettingsMenu extends Gui {
    private static final int SLOT_LABEL = 4;
    private static final int SLOT_ICON = 13;
    private static final int SLOT_CONFIRM = 22;

    private final KitEditor.Draft draft;

    public static void open(ServerPlayer player, KitEditor.Draft draft) {
        openGui(player, "Kit Settings", (id, inv) -> new KitSettingsMenu(id, inv, player, draft));
    }

    private KitSettingsMenu(int id, Inventory inv, ServerPlayer viewer, KitEditor.Draft draft) {
        super(id, inv, viewer, 3);
        this.draft = draft;
        lockSlotsExcept(slot -> slot == SLOT_ICON); // only the icon slot is a real chest slot
        draw();
    }

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack lime = filler(pane("lime"));
        ItemStack green = filler(pane("green"));
        for (int i = 0; i < 27; i++) {
            int col = i % 9;
            c.setItem(i, (col == 3 || col == 5) ? lime.copy() : green.copy());
        }

        c.setItem(SLOT_LABEL, named(item("paper"),
                line("Kit Icon", ChatFormatting.WHITE),
                line("Put an item in the slot below", ChatFormatting.GRAY)));
        c.setItem(SLOT_ICON, draft.kit.icon.isEmpty() ? ItemStack.EMPTY : draft.kit.icon.copy());
        c.setItem(SLOT_CONFIRM, named(item("lime_wool"),
                line("Confirm", ChatFormatting.GREEN),
                line("Save this kit", ChatFormatting.GRAY)));
    }

    private void syncIcon() {
        draft.kit.icon = getContainer().getItem(SLOT_ICON).copy();
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput type, Player player) {
        if (!isOp()) {
            switched = true;
            viewer.closeContainer();
            return;
        }

        if (slotId == SLOT_CONFIRM) {
            if (plain(type)) confirm();
            else sendAllDataToRemote();
            return;
        }

        vanillaClick(slotId, button, type, player); // icon slot + your inventory behave like a chest
        syncIcon();
    }

    private void confirm() {
        syncIcon();
        int number = draft.index + 1;
        KitEditor.save(viewer, draft);
        CoinAnimator.message(viewer, Component.literal("Kit " + number + " saved.")
                .withStyle(ChatFormatting.GREEN));
        Sounds.play(viewer, KitManager.id("entity.experience_orb.pickup"), 1f, 1f);
        switched = true;
        KitMenu.open(viewer, true);
    }

    /** Shift-click: icon slot <-> your inventory (never into the buttons). */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int chestSize = 27;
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

    /** ESC: back to the Kit Customisation screen (the draft, including the icon, is kept). */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!switched) {
            syncIcon();
            KitEditor.requestReopen(viewer.getUUID());
        }
    }
}
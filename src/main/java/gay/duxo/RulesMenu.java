package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * /rules - a 3-row chest titled "Rules". Everyone can look at the items (nothing can be taken).
 * Ops get an edit brush in the bottom-right corner; with edit mode on they can put items in,
 * take them out and move them around like in a normal chest. Changes are saved straight away.
 *
 *   0 magenta | 1-7 items | 8 magenta
 *   9 purple  | 10-16     | 17 purple
 *   18 magenta| 19-25     | 26 edit brush (ops) / magenta glass (everyone else)
 */
public final class RulesMenu extends Gui {
    private static final int SLOT_EDIT = 26;
    private static final int[] INTERIOR = buildInterior();

    private boolean editing = false;

    private static int[] buildInterior() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            if (i == 0 || i == 8 || i == 9 || i == 17 || i == 18 || i == SLOT_EDIT) continue;
            list.add(i);
        }
        return list.stream().mapToInt(Integer::intValue).toArray();
    }

    private static boolean isInterior(int slot) {
        for (int s : INTERIOR) if (s == slot) return true;
        return false;
    }

    public static void open(ServerPlayer player) {
        openGui(player, "Rules", (id, inv) -> new RulesMenu(id, inv, player));
    }

    private RulesMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 3);
        draw();
    }

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    @Override
    protected boolean allowInventory() {
        return editing && isOp(); // ops pick items up from their own inventory
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack light = filler(pane("magenta"));
        ItemStack dark = filler(pane("purple"));

        for (int i = 0; i < 27; i++) c.setItem(i, ItemStack.EMPTY);
        c.setItem(0, light.copy());
        c.setItem(8, light.copy());
        c.setItem(18, light.copy());
        c.setItem(9, dark.copy());
        c.setItem(17, dark.copy());

        for (int slot : INTERIOR) {
            ItemStack stored = FracturedMinirounds.RULES.get(slot);
            if (stored != null) c.setItem(slot, stored.copy());
        }

        if (isOp()) {
            Component name = Component.literal(editing ? "Edit Rules (ON)" : "Edit Rules")
                    .withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.GOLD));
            ItemStack brush = named(Items.BRUSH, name);
            if (editing) brush.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            c.setItem(SLOT_EDIT, brush);
        } else {
            c.setItem(SLOT_EDIT, light.copy());
        }
    }

    /** Copies what is in the chest right now into the saved rules. */
    private void captureAndSave() {
        Container c = getContainer();
        for (int slot : INTERIOR) {
            ItemStack stack = c.getItem(slot);
            if (stack.isEmpty()) FracturedMinirounds.RULES.remove(slot);
            else FracturedMinirounds.RULES.put(slot, stack);
        }
        FracturedMinirounds.RULES.save(viewer.level().getServer());
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!MiniroundConfig.rules) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (editing && !isOp()) { // got de-opped mid-edit
            editing = false;
            draw();
        }

        if (slot == SLOT_EDIT && plain(type) && isOp()) {
            editing = !editing;
            draw();
            return;
        }

        // Edit mode: normal pick up / place clicks on the item slots. Everything else (shift-click,
        // drags, number keys, drops) is blocked so the decoration glass can never be moved.
        if (editing && isInterior(slot) && type == ContainerInput.PICKUP) {
            vanillaClick(slot, button, type, viewer);
            captureAndSave();
        }
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (editing && isOp()) captureAndSave();
    }
}
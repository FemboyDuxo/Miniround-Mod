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
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/**
 * "Select Kit" GUI (3 rows).
 *   row 1: lime glass            row 2: lime | 7 kit slots | green     row 3: green, Confirm in the middle, Edit Kits brush (ops) at the end
 * With --kits active, closing it with ESC brings it back until the player confirms a kit.
 * With edit mode on, an admin clicks a kit slot to open the Kit Customisation screen for it.
 */
public final class KitMenu extends Gui {
    private static final int[] KIT_SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int SLOT_CONFIRM = 22;
    private static final int SLOT_EDIT = 26;

    private boolean editing;

    public static void open(ServerPlayer player, boolean editing) {
        openGui(player, "Select Kit", (id, inv) -> new KitMenu(id, inv, player, editing));
    }

    private KitMenu(int id, Inventory inv, ServerPlayer viewer, boolean editing) {
        super(id, inv, viewer, 3);
        this.editing = editing && isOp();
        draw();
    }

    public boolean isEditing() {
        return editing;
    }

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    // ---------------------------------------------------------------- drawing

    /** True if the icon item has its own name (custom_name, or an item_name that differs from the default). */
    private static boolean hasOwnName(ItemStack icon) {
        if (icon.isEmpty()) return false;
        if (icon.get(DataComponents.CUSTOM_NAME) != null) return true;
        Component itemName = icon.get(DataComponents.ITEM_NAME);
        Component defaultName = new ItemStack(icon.getItem()).get(DataComponents.ITEM_NAME);
        return itemName != null && !itemName.equals(defaultName);
    }

    /** The icon's own name if it has one (rename it in an anvil before using it), otherwise "Kit N". */
    private Component kitName(int idx, Kit kit) {
        if (hasOwnName(kit.icon)) {
            Component custom = kit.icon.get(DataComponents.CUSTOM_NAME);
            return custom != null ? custom : kit.icon.get(DataComponents.ITEM_NAME);
        }
        return line("Kit " + (idx + 1), ChatFormatting.GREEN);
    }

    /** The kit's icon if it has one, otherwise its first item, otherwise a chest. */
    private ItemStack iconFor(Kit kit) {
        ItemStack icon;
        if (!kit.icon.isEmpty()) {
            icon = kit.icon.copy();
        } else if (!kit.allItems().isEmpty()) {
            icon = kit.allItems().get(0).copy();
        } else {
            icon = new ItemStack(item("chest"));
        }
        icon.setCount(1);
        icon.remove(DataComponents.CONTAINER);
        icon.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        return icon;
    }

    private ItemStack display(int idx, Kit kit, boolean selected) {
        ItemStack icon = iconFor(kit);
        icon.set(DataComponents.CUSTOM_NAME, kitName(idx, kit));

        List<Component> lore = new ArrayList<>();
        ItemLore ownLore = kit.icon.isEmpty() ? null : kit.icon.get(DataComponents.LORE);
        if (ownLore != null) lore.addAll(ownLore.lines());

        List<ItemStack> contents = kit.allItems();
        int shown = 0;
        for (ItemStack s : contents) {
            if (shown++ >= 8) break;
            lore.add(Component.literal(" " + s.getCount() + "x ")
                    .withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY))
                    .append(s.getHoverName()));
        }
        if (contents.size() > 8) lore.add(line("+" + (contents.size() - 8) + " more...", ChatFormatting.DARK_GRAY));
        if (contents.isEmpty()) lore.add(line("(empty kit)", ChatFormatting.DARK_GRAY));
        lore.add(Component.literal(" "));
        if (editing) {
            lore.add(line("Click to customise this kit", ChatFormatting.YELLOW));
            lore.add(line("Q: remove this kit", ChatFormatting.RED));
        } else {
            lore.add(selected ? line("Selected", ChatFormatting.GREEN) : line("Click to select", ChatFormatting.YELLOW));
        }
        icon.set(DataComponents.LORE, new ItemLore(lore));
        if (selected) icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return icon;
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack lime = filler(pane("lime"));
        ItemStack green = filler(pane("green"));
        for (int i = 0; i < 27; i++) {
            if (i >= 10 && i <= 16) c.setItem(i, ItemStack.EMPTY);
            else c.setItem(i, i <= 9 ? lime.copy() : green.copy());
        }

        Integer sel = KitManager.selected(viewer.getUUID());
        for (int i = 0; i < KitData.MAX_KITS; i++) {
            Kit kit = FracturedMinirounds.KITS.get(i);
            if (kit != null) c.setItem(KIT_SLOTS[i], display(i, kit, sel != null && sel == i));
        }

        // Confirm button: red until a kit is selected, then green.
        if (!editing && KitManager.isPending(viewer.getUUID())) {
            Kit chosen = sel == null ? null : FracturedMinirounds.KITS.get(sel);
            if (chosen != null) {
                c.setItem(SLOT_CONFIRM, named(item("lime_concrete"),
                        Component.literal("Confirm").withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.GREEN)),
                        Component.literal("Take ").withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY))
                                .append(kitName(sel, chosen))));
            } else {
                c.setItem(SLOT_CONFIRM, named(item("red_concrete"),
                        line("Confirm", ChatFormatting.RED),
                        Component.literal("You have no Kit selected")
                                .withStyle(Style.EMPTY.withItalic(true).withColor(ChatFormatting.RED))));
            }
        }

        // Edit button (ops only; everyone else just sees green glass).
        if (isOp()) {
            Component name = Component.literal(editing ? "Edit Kits (ON)" : "Edit Kits")
                    .withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.GOLD));
            ItemStack brush = named(Items.BRUSH, name);
            if (editing) brush.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            c.setItem(SLOT_EDIT, brush);
        }
    }

    // ---------------------------------------------------------------- clicks

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (editing && !isOp()) { // got de-opped mid-edit
            editing = false;
            draw();
        }

        if (slot == SLOT_EDIT && plain(type) && isOp()) {
            editing = !editing;
            draw();
            return;
        }
        if (slot == SLOT_CONFIRM && plain(type) && !editing) {
            confirm();
            return;
        }

        int index = -1;
        for (int i = 0; i < KIT_SLOTS.length; i++) if (KIT_SLOTS[i] == slot) index = i;
        if (index < 0) return;

        Kit existing = FracturedMinirounds.KITS.get(index);

        if (!editing) {
            if (existing != null && plain(type)) {
                KitManager.select(viewer.getUUID(), index);
                draw();
            }
            return;
        }

        // ---- edit mode (ops) ----
        if (type == ContainerInput.THROW) {
            if (existing == null) return;
            FracturedMinirounds.KITS.remove(index);
            KitEditor.Draft draft = KitEditor.get(viewer.getUUID());
            if (draft != null && draft.index == index) KitEditor.discard(viewer.getUUID());
            FracturedMinirounds.KITS.save(viewer.level().getServer());
            draw();
        } else if (plain(type)) {
            KitEditor.Draft draft = KitEditor.start(viewer, index);
            if (draft == null) { // an unsaved draft of another kit is still open
                KitEditor.Draft current = KitEditor.get(viewer.getUUID());
                CoinAnimator.message(viewer, Component.literal("You have an unsaved draft of kit "
                        + (current.index + 1) + ". Use /kr to continue it.").withStyle(ChatFormatting.RED));
                return;
            }
            switched = true;
            KitCustomMenu.open(viewer, draft);
        }
    }

    private void confirm() {
        if (!KitManager.isPending(viewer.getUUID())) return;
        Integer sel = KitManager.selected(viewer.getUUID());
        Kit kit = sel == null ? null : FracturedMinirounds.KITS.get(sel);
        if (kit == null) {
            CoinAnimator.message(viewer, Component.literal("You have no kit selected.")
                    .withStyle(ChatFormatting.RED));
            Sounds.play(viewer, KitManager.id("entity.villager.no"), 1f, 1f);
            return;
        }
        claim(kit);
        switched = true;
        viewer.closeContainer();
    }

    /** Marks the player as done (so the menu stops coming back) and hands over the kit. */
    private void claim(Kit kit) {
        KitManager.markDone(viewer.getUUID());
        BuildComp.onKitDone(viewer); // --buildcomp: the competition menu comes after the kit
        Sounds.play(viewer, KitManager.id("entity.experience_orb.pickup"), 1f, 1f);
        // Being revived? Then the kit is handed over when they come back (see ReviveManager).
        if (!ReviveManager.onKitChosen(viewer, kit)) KitManager.give(viewer, kit);
    }

    /**
     * ESC (or any other close) while they still owe a kit choice:
     *  - kit selected  -> they get that kit,
     *  - nothing selected -> the menu comes back next tick.
     */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!KitManager.isPending(viewer.getUUID())) return;

        Integer sel = KitManager.selected(viewer.getUUID());
        Kit kit = sel == null ? null : FracturedMinirounds.KITS.get(sel);
        if (!editing && kit != null) {
            claim(kit);
        } else {
            KitManager.requestReopen(viewer.getUUID());
        }
    }
}
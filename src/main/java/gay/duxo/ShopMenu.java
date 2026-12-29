package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * Server-side "small chest" (9x3) shop. The client sees a vanilla chest; every click is
 * intercepted here, so nothing can be taken out of it.
 *
 * Layout (slot numbers):
 *   0 glass | 1-7 items | 8 glass
 *   9 prev  | 10-16 items | 17 next
 *   18 glass| 19-25 items | 26 edit brush (ops) / glass (everyone else)
 */
public class ShopMenu extends ChestMenu {
    private static final int SLOT_PREV = 9;
    private static final int SLOT_NEXT = 17;
    private static final int SLOT_EDIT = 26;
    private static final int[] ITEM_SLOTS = buildItemSlots();
    private static final int PER_PAGE = ITEM_SLOTS.length; // 21
    private static final Item LIGHT_GLASS = item("light_blue_stained_glass_pane");
    private static final Item DARK_GLASS = item("blue_stained_glass_pane");

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path));
    }

    private final ServerPlayer viewer;
    private final ShopData shop;
    private boolean editing = false;
    private int page = 0;

    private static int[] buildItemSlots() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            if (i == 0 || i == 8 || i == SLOT_PREV || i == SLOT_NEXT || i == 18 || i == SLOT_EDIT) continue;
            list.add(i);
        }
        return list.stream().mapToInt(Integer::intValue).toArray();
    }

    public static void open(ServerPlayer player, ShopData shop) {
        MenuProvider provider = new SimpleMenuProvider(
                (id, inv, p) -> new ShopMenu(id, inv, (ServerPlayer) p, shop),
                Component.literal("Miniround Shop"));
        player.openMenu(provider);
    }

    private ShopMenu(int id, Inventory inv, ServerPlayer viewer, ShopData shop) {
        super(MenuType.GENERIC_9x3, id, inv, new SimpleContainer(27), 3);
        this.viewer = viewer;
        this.shop = shop;
        refresh();
    }

    // ---------------------------------------------------------------- helpers

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private int pageCount() {
        int pages = Math.max(1, shop.lastIndex() / PER_PAGE + 1);
        if (editing) pages++; // spare empty page so ops can add more
        return pages;
    }

    private int localIndex(int slot) {
        for (int i = 0; i < ITEM_SLOTS.length; i++) if (ITEM_SLOTS[i] == slot) return i;
        return -1;
    }

    private static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(Style.EMPTY.withItalic(false).withColor(color));
    }

    private static ItemStack named(Item item, Component name, Component... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, name);
        if (lore.length > 0) s.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        return s;
    }

    private static ItemStack glass(Item pane) {
        return named(pane, Component.literal(" "));
    }

    private ItemStack display(ShopData.Entry e) {
        ItemStack s = e.stack().copy();
        List<Component> extra = new ArrayList<>();
        extra.add(line(e.price() + " coins", ChatFormatting.GOLD));
        if (editing) {
            extra.add(line("Left / Right click: +1 / -1", ChatFormatting.GRAY));
            extra.add(line("Shift + click: +10 / -10", ChatFormatting.GRAY));
            extra.add(line("Click with an item: replace", ChatFormatting.GRAY));
            extra.add(line("Q: remove from shop", ChatFormatting.RED));
        } else {
            extra.add(line("Click to buy", ChatFormatting.YELLOW));
        }
        s.update(DataComponents.LORE, ItemLore.EMPTY, lore -> {
            List<Component> all = new ArrayList<>(lore.lines());
            all.addAll(extra);
            return new ItemLore(all);
        });
        return s;
    }

    // ---------------------------------------------------------------- drawing

    private void refresh() {
        Container c = getContainer();
        page = Math.min(page, pageCount() - 1);

        for (int i = 0; i < 27; i++) c.setItem(i, ItemStack.EMPTY);

        c.setItem(0, glass(LIGHT_GLASS));
        c.setItem(8, glass(LIGHT_GLASS));
        c.setItem(18, glass(DARK_GLASS));

        String pageText = "Page " + (page + 1) + "/" + pageCount();
        c.setItem(SLOT_PREV, page > 0
                ? named(Items.ARROW, line("Previous Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY))
                : glass(LIGHT_GLASS));
        c.setItem(SLOT_NEXT, page < pageCount() - 1
                ? named(Items.ARROW, line("Next Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY))
                : glass(LIGHT_GLASS));

        if (isOp()) {
            Component name = Component.literal(editing ? "Edit Shop (ON)" : "Edit Shop")
                    .withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.GOLD));
            ItemStack brush = named(Items.BRUSH, name);
            if (editing) brush.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            c.setItem(SLOT_EDIT, brush);
        } else {
            c.setItem(SLOT_EDIT, glass(DARK_GLASS));
        }

        int base = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE; i++) {
            ShopData.Entry e = shop.get(base + i);
            if (e != null) c.setItem(ITEM_SLOTS[i], display(e));
        }
    }

    // ---------------------------------------------------------------- clicks

    @Override
    public void clicked(int slotId, int button, ContainerInput type, Player player) {
        if (!MiniroundConfig.shop) { // shop got disabled while open
            viewer.closeContainer();
            return;
        }
        // Player's own inventory area: only usable in edit mode (to pick up an item to add).
        if (slotId >= 27) {
            if (editing && isOp() && type == ContainerInput.PICKUP) {
                super.clicked(slotId, button, type, player);
            } else {
                sendAllDataToRemote();
            }
            return;
        }
        if (slotId >= 0) {
            handleShopClick(slotId, button, type);
        }
        // Undo whatever the client predicted locally.
        sendAllDataToRemote();
    }

    private void handleShopClick(int slot, int button, ContainerInput type) {
        if (editing && !isOp()) { // got de-opped mid-edit
            editing = false;
            refresh();
        }
        boolean plain = type == ContainerInput.PICKUP || type == ContainerInput.QUICK_MOVE;

        if (slot == SLOT_PREV && plain && page > 0) { page--; refresh(); return; }
        if (slot == SLOT_NEXT && plain && page < pageCount() - 1) { page++; refresh(); return; }
        if (slot == SLOT_EDIT && plain && isOp()) { editing = !editing; refresh(); return; }

        int local = localIndex(slot);
        if (local < 0) return;
        int index = page * PER_PAGE + local;
        ShopData.Entry entry = shop.get(index);

        if (!editing) {
            if (entry != null && plain) buy(entry);
            return;
        }

        // ---- edit mode (op only) ----
        ItemStack carried = getCarried();
        if (entry == null) {
            if (type == ContainerInput.PICKUP && !carried.isEmpty()) {
                shop.put(index, carried, MiniroundConfig.shopDefaultPrice);
                saveAndRefresh();
            }
            return;
        }
        if (type == ContainerInput.THROW) {
            shop.remove(index);
            saveAndRefresh();
        } else if (type == ContainerInput.PICKUP && !carried.isEmpty()) {
            shop.put(index, carried, entry.price()); // swap item, keep price
            saveAndRefresh();
        } else if (plain) {
            int step = (type == ContainerInput.QUICK_MOVE) ? 10 : 1;
            int delta = (button == 0) ? step : -step;
            shop.put(index, entry.stack(), Math.max(1, entry.price() + delta));
            saveAndRefresh();
        }
    }

    private void saveAndRefresh() {
        shop.save(viewer.level().getServer());
        refresh();
    }

    private void buy(ShopData.Entry entry) {
        if (Coins.get(viewer) < entry.price()) {
            CoinAnimator.message(viewer, Component.literal("Not enough coins! You need " + entry.price() + ".")
                    .withStyle(ChatFormatting.RED));
            Sounds.play(viewer, Identifier.withDefaultNamespace("entity.villager.no"), 1.0f, 1.0f);
            return;
        }
        Coins.add(viewer, -entry.price());
        ItemStack give = entry.stack().copy();
        viewer.getInventory().add(give);
        if (!give.isEmpty()) { // inventory full -> drop at feet
            viewer.level().addFreshEntity(new ItemEntity(viewer.level(), viewer.getX(), viewer.getY(), viewer.getZ(), give));
        }
        Sounds.play(viewer, Identifier.withDefaultNamespace("entity.experience_orb.pickup"), 1.0f, 1.0f);
        // Resource-pack sound later: Sounds.play(viewer, "sound_test", 1f, 1f);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
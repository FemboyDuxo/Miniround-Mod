package gay.duxo.miniround;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.function.IntPredicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/** Base for server-side chest GUIs: every click is intercepted, nothing can be moved. */
public abstract class Gui extends ChestMenu {
    protected interface Factory {
        Gui create(int id, Inventory inv);
    }

    protected final ServerPlayer viewer;
    private final int size;
    /** Set to true right before opening another menu / closing, so we don't resync a dead menu. */
    protected boolean switched = false;

    protected Gui(int id, Inventory inv, ServerPlayer viewer, int rows) {
        super(rows == 6 ? MenuType.GENERIC_9x6 : MenuType.GENERIC_9x3, id, inv, new SimpleContainer(rows * 9), rows);
        this.viewer = viewer;
        this.size = rows * 9;
    }

    /** A slot nothing can be put into or taken out of (buttons, filler glass), whatever click is used. */
    protected static final class LockedSlot extends Slot {
        LockedSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 0; // also stops shift-click from merging into the item that sits there
        }
    }

    /**
     * Locks every chest slot that {@code editable} rejects. The rest keep their normal slot
     * behaviour, so the vanilla click logic (shift-click, drag, number keys...) is safe to use.
     */
    protected void lockSlotsExcept(IntPredicate editable) {
        for (int i = 0; i < size; i++) {
            if (editable.test(i)) continue;
            Slot old = this.slots.get(i);
            Slot locked = new LockedSlot(old.container, old.getContainerSlot(), old.x, old.y);
            locked.index = old.index;
            this.slots.set(i, locked);
        }
    }

    protected abstract void draw();

    protected abstract void onSlot(int slot, int button, ContainerInput type);

    @Override
    public void clicked(int slotId, int button, ContainerInput type, Player player) {
        // Subclasses (e.g. edit modes) can let the player pick items up from their own inventory.
        if (slotId >= size && allowInventory() && type == ContainerInput.PICKUP) {
            super.clicked(slotId, button, type, player);
            return;
        }
        if (slotId >= 0 && slotId < size) onSlot(slotId, button, type);
        if (!switched) sendAllDataToRemote();
    }

    protected boolean allowInventory() {
        return false;
    }

    /** Runs the normal chest click logic (picking up / placing items) for one click. */
    protected void vanillaClick(int slotId, int button, ContainerInput type, Player player) {
        super.clicked(slotId, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    protected static void openGui(ServerPlayer player, String title, Factory factory) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> factory.create(id, inv), Component.literal(title)));
    }

    // ------------------------------------------------------------ item helpers

    protected static boolean plain(ContainerInput t) {
        return t == ContainerInput.PICKUP || t == ContainerInput.QUICK_MOVE;
    }

    protected static boolean isBorder(int slot) {
        int col = slot % 9;
        return col == 0 || col == 8;
    }

    /** Slots of the 6-row board interior: rows 1-5, columns 2-8 (35 slots). */
    protected static int[] interior35() {
        int[] out = new int[35];
        int n = 0;
        for (int r = 0; r < 5; r++) for (int c = 1; c <= 7; c++) out[n++] = r * 9 + c;
        return out;
    }

    public static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path));
    }

    public static Item pane(String color) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(color + "_stained_glass_pane"));
    }

    public static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(Style.EMPTY.withItalic(false).withColor(color));
    }

    public static ItemStack named(Item item, Component name, Component... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, name);
        if (lore.length > 0) s.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        return s;
    }

    public static ItemStack filler(Item pane) {
        return named(pane, Component.literal(" "));
    }

    /**
     * Player head that the client resolves by name ("Dynamic" profile), so it works for
     * offline players too. Falls back to a plain head if the item can't be built.
     */
    protected ItemStack head(String playerName) {
        JsonObject components = new JsonObject();
        components.addProperty("minecraft:profile", playerName);
        JsonObject root = new JsonObject();
        root.addProperty("id", "minecraft:player_head");
        root.addProperty("count", 1);
        root.add("components", components);
        RegistryOps<JsonElement> ops = viewer.level().getServer().registryAccess()
                .createSerializationContext(JsonOps.INSTANCE);
        return ItemStack.CODEC.parse(ops, root).result().orElseGet(() -> {
            FracturedMinirounds.LOGGER.warn("Could not build head for {}", playerName);
            return new ItemStack(Items.PLAYER_HEAD);
        });
    }
}
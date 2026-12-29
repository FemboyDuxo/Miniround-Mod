package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * One kit: armor, a full inventory layout and an optional icon.
 *   armor[0..3]  = helmet, chestplate, leggings, boots
 *   offhand      = the offhand slot
 *   items[0..8]  = hotbar,  items[9..35] = main inventory (same numbering as the player's inventory)
 */
public final class Kit {
    public static final int ARMOR_SLOTS = 4;
    public static final int INVENTORY_SLOTS = 36;

    /** Shown in the Select Kit menu. EMPTY = use the kit's first item. May carry a custom name / item model. */
    public ItemStack icon = ItemStack.EMPTY;
    public ItemStack offhand = ItemStack.EMPTY;
    public final ItemStack[] armor = new ItemStack[ARMOR_SLOTS];
    public final ItemStack[] items = new ItemStack[INVENTORY_SLOTS];

    public Kit() {
        Arrays.fill(armor, ItemStack.EMPTY);
        Arrays.fill(items, ItemStack.EMPTY);
    }

    public Kit copy() {
        Kit k = new Kit();
        k.icon = icon.copy();
        k.offhand = offhand.copy();
        for (int i = 0; i < armor.length; i++) k.armor[i] = armor[i].copy();
        for (int i = 0; i < items.length; i++) k.items[i] = items[i].copy();
        return k;
    }

    /** Every non-empty stack: armor first, then the offhand, then hotbar and inventory. */
    public List<ItemStack> allItems() {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : armor) if (!s.isEmpty()) out.add(s);
        if (!offhand.isEmpty()) out.add(offhand);
        for (ItemStack s : items) if (!s.isEmpty()) out.add(s);
        return out;
    }
}
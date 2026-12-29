package gay.duxo.miniround;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/** The Bounty Board: large chest, red glass side columns, one player head per bounty. */
public final class BountyBoardMenu extends Gui {
    private static final int SLOT_PREV = 47;
    private static final int SLOT_ADD = 49;
    private static final int SLOT_NEXT = 51;
    private static final int[] INTERIOR = interior35();
    private static final int PER_PAGE = INTERIOR.length;

    private int page = 0;

    public static void open(ServerPlayer player) {
        openGui(player, "Bounty", (id, inv) -> new BountyBoardMenu(id, inv, player));
    }

    private BountyBoardMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 6);
        draw();
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack red = filler(pane("red"));
        for (int i = 0; i < 54; i++) c.setItem(i, isBorder(i) ? red.copy() : ItemStack.EMPTY);

        List<BountyData.Bounty> list = FracturedMinirounds.BOUNTIES.all();
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.min(page, pages - 1);

        for (int i = 0; i < PER_PAGE; i++) {
            int idx = page * PER_PAGE + i;
            if (idx >= list.size()) break;
            c.setItem(INTERIOR[i], bountyHead(list.get(idx)));
        }

        // "Add Bounty" (vanilla sword; swap for a custom item_model from your pack if you like)
        ItemStack add = named(Items.IRON_SWORD,
                Component.literal("Add Bounty").withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.RED)),
                line("Click to put a bounty on a player", ChatFormatting.GRAY));
        add.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        c.setItem(SLOT_ADD, add);

        String pageText = "Page " + (page + 1) + "/" + pages;
        if (page > 0) c.setItem(SLOT_PREV, named(Items.ARROW, line("Previous Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY)));
        if (page < pages - 1) c.setItem(SLOT_NEXT, named(Items.ARROW, line("Next Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY)));
    }

    private ItemStack bountyHead(BountyData.Bounty b) {
        ItemStack s = head(b.name);
        MutableComponent title = Component.literal(b.name).withStyle(ChatFormatting.RED)
                .append(Component.literal(" - ").withStyle(ChatFormatting.RED))
                .append(Bounties.reward(b.coins, b.lives));
        s.set(DataComponents.CUSTOM_NAME, title);
        return s;
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!MiniroundConfig.bounties) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (!plain(type)) return;

        if (slot == SLOT_ADD) {
            switched = true;
            BountyTargetMenu.open(viewer);
        } else if (slot == SLOT_PREV && page > 0) {
            page--;
            draw();
        } else if (slot == SLOT_NEXT) {
            page++;
            draw(); // draw() clamps the page
        }
    }
}
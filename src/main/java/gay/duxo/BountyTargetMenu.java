package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Step 1 of adding a bounty: pick an online player. */
public final class BountyTargetMenu extends Gui {
    private record Target(UUID id, String name) {}

    private static final int SLOT_PREV = 47;
    private static final int SLOT_BACK = 49;
    private static final int SLOT_NEXT = 51;
    private static final int[] INTERIOR = interior35();
    private static final int PER_PAGE = INTERIOR.length;

    private final List<Target> targets = new ArrayList<>();
    private int page = 0;

    public static void open(ServerPlayer player) {
        openGui(player, "Select a Player", (id, inv) -> new BountyTargetMenu(id, inv, player));
    }

    private BountyTargetMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 6);
        for (ServerPlayer p : viewer.level().getServer().getPlayerList().getPlayers()) {
            if (p != viewer) targets.add(new Target(p.getUUID(), p.getScoreboardName()));
        }
        targets.sort(Comparator.comparing(t -> t.name().toLowerCase()));
        draw();
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack red = filler(pane("red"));
        for (int i = 0; i < 54; i++) c.setItem(i, isBorder(i) ? red.copy() : ItemStack.EMPTY);

        int pages = Math.max(1, (targets.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.min(page, pages - 1);

        for (int i = 0; i < PER_PAGE; i++) {
            int idx = page * PER_PAGE + i;
            if (idx >= targets.size()) break;
            Target t = targets.get(idx);
            ItemStack s = head(t.name());
            s.set(DataComponents.CUSTOM_NAME, line(t.name(), ChatFormatting.AQUA));
            s.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(
                    List.of(line("Click to put a bounty on them", ChatFormatting.GRAY))));
            c.setItem(INTERIOR[i], s);
        }

        c.setItem(SLOT_BACK, named(Items.BARRIER, line("Back", ChatFormatting.RED)));
        String pageText = "Page " + (page + 1) + "/" + pages;
        if (page > 0) c.setItem(SLOT_PREV, named(Items.ARROW, line("Previous Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY)));
        if (page < pages - 1) c.setItem(SLOT_NEXT, named(Items.ARROW, line("Next Page", ChatFormatting.YELLOW), line(pageText, ChatFormatting.GRAY)));
        if (targets.isEmpty()) {
            c.setItem(22, named(Items.PAPER, line("No other players online", ChatFormatting.GRAY)));
        }
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!MiniroundConfig.bounties) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (!plain(type)) return;

        if (slot == SLOT_BACK) {
            switched = true;
            BountyBoardMenu.open(viewer);
        } else if (slot == SLOT_PREV && page > 0) {
            page--;
            draw();
        } else if (slot == SLOT_NEXT) {
            page++;
            draw();
        } else {
            for (int i = 0; i < PER_PAGE; i++) {
                if (INTERIOR[i] != slot) continue;
                int idx = page * PER_PAGE + i;
                if (idx < targets.size()) {
                    Target t = targets.get(idx);
                    switched = true;
                    BountyEditMenu.open(viewer, t.id(), t.name());
                }
                return;
            }
        }
    }
}
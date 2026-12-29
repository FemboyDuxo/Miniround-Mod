package gay.duxo.miniround;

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
import net.minecraft.world.item.component.ItemLore;

/** "Confirm?" - Lime Wool = Confirm, the reported player's head in the middle, Red Wool = Cancel. */
public final class ReportConfirmMenu extends Gui {
    private static final int SLOT_CONFIRM = 11;
    private static final int SLOT_HEAD = 13;
    private static final int SLOT_CANCEL = 15;

    private final UUID targetId;
    private final String targetName;
    private final String reason;

    public static void open(ServerPlayer player, UUID targetId, String targetName, String reason) {
        openGui(player, "Confirm?",
                (id, inv) -> new ReportConfirmMenu(id, inv, player, targetId, targetName, reason));
    }

    private ReportConfirmMenu(int id, Inventory inv, ServerPlayer viewer, UUID targetId,
                              String targetName, String reason) {
        super(id, inv, viewer, 3);
        this.targetId = targetId;
        this.targetName = targetName;
        this.reason = reason;
        draw();
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack red = filler(pane("red"));
        for (int i = 0; i < 27; i++) c.setItem(i, isBorder(i) ? red.copy() : ItemStack.EMPTY);

        c.setItem(SLOT_CONFIRM, named(item("lime_wool"), line("Confirm", ChatFormatting.GREEN)));

        ItemStack head = head(targetName);
        head.set(DataComponents.CUSTOM_NAME, line(targetName, ChatFormatting.WHITE));
        head.set(DataComponents.LORE, new ItemLore(List.of(line("Reason: " + reason, ChatFormatting.GRAY))));
        c.setItem(SLOT_HEAD, head);

        c.setItem(SLOT_CANCEL, named(item("red_wool"), line("Cancel", ChatFormatting.RED)));
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!plain(type)) return;

        if (slot == SLOT_CONFIRM) {
            switched = true;
            viewer.closeContainer();
            Reports.submit(viewer, targetId, targetName, reason);
        } else if (slot == SLOT_CANCEL) {
            switched = true;
            viewer.closeContainer();
        }
    }
}
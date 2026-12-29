package gay.duxo.miniround;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * "Build Competition" (3 rows): Compete (lime wool) | the explanation (paper) | Don't Compete (red wool).
 * Closing it with ESC asks again until the player has answered.
 */
public final class BuildCompMenu extends Gui {
    private static final int SLOT_COMPETE = 12;
    private static final int SLOT_INFO = 13;
    private static final int SLOT_DECLINE = 14;

    public static void open(ServerPlayer player) {
        openGui(player, "Build Competition", (id, inv) -> new BuildCompMenu(id, inv, player));
    }

    private BuildCompMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 3);
        draw();
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        for (int i = 0; i < 27; i++) c.setItem(i, ItemStack.EMPTY);

        c.setItem(SLOT_COMPETE, named(item("lime_wool"), line("Compete", ChatFormatting.GREEN)));

        int minutes = BuildComp.minutes();
        ItemStack paper = named(item("paper"), line("Build Competition", ChatFormatting.WHITE));
        paper.set(DataComponents.LORE, new ItemLore(List.of(
                line("The build competition will give you " + minutes + " minute" + (minutes == 1 ? "" : "s")
                        + " to make a build.", ChatFormatting.GRAY),
                line("you can do /build team to create a team if you would like to compete in a group.",
                        ChatFormatting.GRAY),
                line("The winner gets " + MiniroundConfig.buildcompWinCoins
                        + " coins split between the builders.", ChatFormatting.GRAY))));
        c.setItem(SLOT_INFO, paper);

        c.setItem(SLOT_DECLINE, named(item("red_wool"), line("Don't Compete", ChatFormatting.RED)));
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!plain(type)) return;

        if (slot == SLOT_COMPETE || slot == SLOT_DECLINE) {
            BuildComp.decide(viewer, slot == SLOT_COMPETE);
            switched = true;
            viewer.closeContainer();
        }
    }

    /** ESC without an answer: the menu comes back. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!switched) BuildComp.requestPrompt(viewer.getUUID());
    }
}
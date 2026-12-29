package gay.duxo.miniround;

import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;

/**
 * Anvil screen used as a text box for the "Other" reason.
 * A paper named "Type Here" sits in the input slot; whatever the player types becomes its name.
 * The output slot is replaced by a light green stained glass "Confirm". Nothing can be taken out
 * of the anvil, and no XP is charged: clicking Confirm just sends the report.
 */
public final class ReportAnvilMenu extends AnvilMenu {
    private static final String PLACEHOLDER = "Type Here";

    private final ServerPlayer viewer;
    private final UUID targetId;
    private final String targetName;
    private String typed = "";

    public static void open(ServerPlayer player, UUID targetId, String targetName) {
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new ReportAnvilMenu(id, inv, player, targetId, targetName),
                Component.literal("Report Reason")));
    }

    private ReportAnvilMenu(int id, Inventory inv, ServerPlayer viewer, UUID targetId, String targetName) {
        super(id, inv, ContainerLevelAccess.NULL);
        this.viewer = viewer;
        this.targetId = targetId;
        this.targetName = targetName;

        ItemStack input = new ItemStack(Gui.item("paper"));
        input.set(DataComponents.CUSTOM_NAME, Component.literal(PLACEHOLDER));
        getSlot(0).set(input);
    }

    /** Runs whenever the typed name changes: swap the renamed result for the Confirm button. */
    @Override
    public void createResult() {
        super.createResult();
        if (viewer == null) return; // called while the menu is still being constructed

        ItemStack result = getSlot(2).getItem();
        String text = "";
        if (!result.isEmpty()) {
            Component name = result.get(DataComponents.CUSTOM_NAME);
            if (name != null) text = name.getString().trim();
        }

        if (text.isEmpty() || text.equals(PLACEHOLDER)) {
            typed = "";
            getSlot(2).set(ItemStack.EMPTY);
        } else {
            typed = text;
            getSlot(2).set(Gui.named(Gui.item("lime_stained_glass"), Gui.line("Confirm", ChatFormatting.GREEN)));
        }
        setData(0, 0); // hide the "Enchantment Cost" text
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput type, Player player) {
        boolean takeClick = type == ContainerInput.PICKUP || type == ContainerInput.QUICK_MOVE;
        if (slotId == 2 && takeClick && !typed.isEmpty()) {
            String reason = typed;
            viewer.closeContainer();
            Reports.submit(viewer, targetId, targetName, reason);
            return;
        }
        sendAllDataToRemote(); // block every other click and undo the client's guess
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
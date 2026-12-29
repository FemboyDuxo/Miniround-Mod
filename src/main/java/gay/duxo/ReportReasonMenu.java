package gay.duxo.miniround;

import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/** "Report [Player]" - pick a reason. */
public final class ReportReasonMenu extends Gui {
    private static final int SLOT_CHEATING = 11;
    private static final int SLOT_LANGUAGE = 12;
    private static final int SLOT_SKIN = 13;
    private static final int SLOT_GRIEFING = 14;
    private static final int SLOT_OTHER = 15;

    private final UUID targetId;
    private final String targetName;

    public static void open(ServerPlayer player, UUID targetId, String targetName) {
        openGui(player, "Report [" + targetName + "]",
                (id, inv) -> new ReportReasonMenu(id, inv, player, targetId, targetName));
    }

    private ReportReasonMenu(int id, Inventory inv, ServerPlayer viewer, UUID targetId, String targetName) {
        super(id, inv, viewer, 3);
        this.targetId = targetId;
        this.targetName = targetName;
        draw();
    }

    private static ItemStack button(String itemPath, String name) {
        return named(item(itemPath), line(name, ChatFormatting.WHITE));
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack red = filler(pane("red"));
        for (int i = 0; i < 27; i++) c.setItem(i, isBorder(i) ? red.copy() : ItemStack.EMPTY);

        ItemStack sword = button("iron_sword", "Cheating");
        sword.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        c.setItem(SLOT_CHEATING, sword);

        c.setItem(SLOT_LANGUAGE, button("writable_book", "Offensive Language or Toxicity"));

        ItemStack skin = head(targetName);
        skin.set(DataComponents.CUSTOM_NAME, line("Offensive Skin", ChatFormatting.WHITE));
        c.setItem(SLOT_SKIN, skin);

        ItemStack tnt = button("tnt", "Griefing");
        Component lore = Component.literal("If they are ").withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY))
                .append(Component.literal("Dark Red").withStyle(ChatFormatting.DARK_RED))
                .append(Component.literal(" then Griefing is allowed").withStyle(ChatFormatting.GRAY));
        tnt.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        c.setItem(SLOT_GRIEFING, tnt);

        c.setItem(SLOT_OTHER, button("stone", "Other"));
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!MiniroundConfig.reports) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (!plain(type)) return;

        String reason = switch (slot) {
            case SLOT_CHEATING -> "Cheating";
            case SLOT_LANGUAGE -> "Offensive Language or Toxicity";
            case SLOT_SKIN -> "Offensive Skin";
            case SLOT_GRIEFING -> "Griefing";
            default -> null;
        };

        if (reason != null) {
            switched = true;
            ReportConfirmMenu.open(viewer, targetId, targetName, reason);
        } else if (slot == SLOT_OTHER) {
            switched = true;
            ReportAnvilMenu.open(viewer, targetId, targetName);
        }
    }
}
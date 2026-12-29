package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * "Revive Menu" (3 rows): the heads of the online players on team lives_0.
 * Click a head: it gets the lore "Click again to confirm". Click the same head again to start the revive.
 */
public final class ReviveMenu extends Gui {
    private record Target(UUID id, String name) {}

    private static final int[] INTERIOR = buildInterior();

    private final List<Target> targets = new ArrayList<>();
    private int selected = -1;

    private static int[] buildInterior() {
        int[] out = new int[21];
        int n = 0;
        for (int row = 0; row < 3; row++) for (int col = 1; col <= 7; col++) out[n++] = row * 9 + col;
        return out;
    }

    public static void open(ServerPlayer player) {
        openGui(player, "Revive Menu", (id, inv) -> new ReviveMenu(id, inv, player));
    }

    private ReviveMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 3);
        for (ServerPlayer p : viewer.level().getServer().getPlayerList().getPlayers()) {
            if (p != viewer && Teams.DEAD_1.equals(Teams.teamOf(p))) {
                targets.add(new Target(p.getUUID(), p.getScoreboardName()));
            }
        }
        targets.sort(Comparator.comparing(t -> t.name().toLowerCase()));
        draw();
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        ItemStack lime = filler(pane("lime"));
        ItemStack green = filler(pane("green"));
        for (int i = 0; i < 27; i++) c.setItem(i, ItemStack.EMPTY);
        for (int slot : new int[] {0, 18, 17}) c.setItem(slot, lime.copy());
        for (int slot : new int[] {9, 8, 26}) c.setItem(slot, green.copy());

        for (int i = 0; i < Math.min(targets.size(), INTERIOR.length); i++) {
            ItemStack head = head(targets.get(i).name());
            head.set(DataComponents.CUSTOM_NAME, line(targets.get(i).name(), ChatFormatting.AQUA));
            if (i == selected) {
                head.set(DataComponents.LORE, new ItemLore(List.of(line("Click again to confirm", ChatFormatting.YELLOW))));
                head.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            c.setItem(INTERIOR[i], head);
        }
        if (targets.isEmpty()) {
            c.setItem(13, named(item("paper"), line("Nobody to revive", ChatFormatting.GRAY),
                    line("Nobody online is on team lives_0", ChatFormatting.DARK_GRAY)));
        }
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!plain(type) || !MiniroundConfig.respawnStar) return;

        int index = -1;
        for (int i = 0; i < INTERIOR.length; i++) if (INTERIOR[i] == slot) index = i;
        if (index < 0 || index >= targets.size()) return;

        if (selected != index) { // first click: ask for confirmation
            selected = index;
            draw();
            return;
        }
        switched = true; // second click: start the revive
        viewer.closeContainer();
        ReviveManager.begin(viewer, targets.get(index).id());
    }
}
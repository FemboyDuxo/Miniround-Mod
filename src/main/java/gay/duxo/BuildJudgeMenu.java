package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * "Build Teams" (6 rows, op only): one paper per team, named after the team, with the members as lore.
 *   Left click:  cycles the team's placement: other -> first place -> last place -> other.
 *   Right click: teleport to the team's home.
 *   Bottom button: "Announce Results" (click twice to confirm) starts the results sequence:
 *                  the first place team wins, the last place team goes on the purple Naughty List.
 */
public final class BuildJudgeMenu extends Gui {
    private static final int MAX_TEAMS = 45;
    private static final int SLOT_ANNOUNCE = 49;

    private final List<BuildTeams.Team> teams = new ArrayList<>();
    private boolean confirming = false;

    public static void open(ServerPlayer player) {
        openGui(player, "Build Teams", (id, inv) -> new BuildJudgeMenu(id, inv, player));
    }

    private BuildJudgeMenu(int id, Inventory inv, ServerPlayer viewer) {
        super(id, inv, viewer, 6);
        List<BuildTeams.Team> all = BuildTeams.all();
        teams.addAll(all.subList(0, Math.min(all.size(), MAX_TEAMS)));
        draw();
    }

    private boolean isOp() {
        return viewer.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        for (int i = 0; i < 54; i++) c.setItem(i, ItemStack.EMPTY);

        for (int i = 0; i < teams.size(); i++) {
            BuildTeams.Team team = teams.get(i);
            BuildComp.Placement placement = BuildComp.placementOf(team);

            List<Component> lore = new ArrayList<>();
            lore.add(switch (placement) {
                case FIRST -> line("Placement: First place", ChatFormatting.GOLD);
                case LAST -> line("Placement: Last place", ChatFormatting.DARK_PURPLE);
                case OTHER -> line("Placement: None", ChatFormatting.GRAY);
            });
            lore.add(line("Members:", ChatFormatting.GRAY));
            for (var member : team.members.entrySet()) {
                boolean owner = member.getKey().equals(team.owner);
                lore.add(line(" " + member.getValue() + (owner ? " (owner)" : ""), ChatFormatting.AQUA));
            }
            lore.add(Component.literal(" "));
            lore.add(line("Left click: change placement", ChatFormatting.GRAY));
            lore.add(line(team.hasHome() ? "Right click: teleport to the team home" : "Right click: (no home set)",
                    ChatFormatting.GRAY));

            ItemStack paper = named(item("paper"), line(team.name, ChatFormatting.WHITE));
            paper.set(DataComponents.LORE, new ItemLore(lore));
            if (placement != BuildComp.Placement.OTHER) paper.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            c.setItem(i, paper);
        }
        if (teams.isEmpty()) {
            c.setItem(22, named(item("barrier"), line("No build teams yet", ChatFormatting.GRAY)));
        }

        // the confirm button, with a summary of what will happen
        BuildTeams.Team first = BuildComp.teamWith(BuildComp.Placement.FIRST);
        BuildTeams.Team last = BuildComp.teamWith(BuildComp.Placement.LAST);
        List<Component> lore = new ArrayList<>();
        lore.add(line("First place: " + (first == null ? "(not chosen)" : first.name), ChatFormatting.GOLD));
        lore.add(line("Last place: " + (last == null ? "(none)" : last.name), ChatFormatting.DARK_PURPLE));
        if (confirming) lore.add(line("Click again to confirm", ChatFormatting.YELLOW));
        ItemStack button = named(item("lime_wool"), line("Announce Results", ChatFormatting.GREEN));
        button.set(DataComponents.LORE, new ItemLore(lore));
        if (confirming) button.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        c.setItem(SLOT_ANNOUNCE, button);
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!isOp()) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (!plain(type)) return;

        if (slot == SLOT_ANNOUNCE) {
            if (BuildComp.teamWith(BuildComp.Placement.FIRST) == null) {
                CoinAnimator.message(viewer, Component.literal("Choose a first place team first.")
                        .withStyle(ChatFormatting.RED));
                return;
            }
            if (!confirming) { // first click: ask for confirmation
                confirming = true;
                draw();
                return;
            }
            switched = true;
            viewer.closeContainer();
            BuildComp.announceResults(viewer.level().getServer(), viewer);
            return;
        }

        if (slot >= teams.size()) return;
        BuildTeams.Team team = teams.get(slot);

        if (button == 1) { // right click: go to the team's home
            String error = BuildTeams.teleportToHome(viewer, team);
            if (error != null) {
                CoinAnimator.message(viewer, Component.literal(error).withStyle(ChatFormatting.RED));
            } else {
                switched = true;
                viewer.closeContainer();
            }
            return;
        }

        BuildComp.cyclePlacement(team); // left click
        confirming = false;
        draw();
    }
}
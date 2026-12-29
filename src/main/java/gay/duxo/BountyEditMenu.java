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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/** Step 2: choose how many coins / lives to put on the target, then confirm. */
public final class BountyEditMenu extends Gui {
    private static final int SLOT_CANCEL = 18;
    private static final int SLOT_CONFIRM = 26;
    private static final int[] COIN_SLOTS = {10, 11, 12, 14, 15, 16};
    private static final int[] COIN_DELTAS = {-100, -10, -1, 1, 10, 100};
    private static final int[] LIFE_SLOTS = {20, 24};
    private static final int[] LIFE_DELTAS = {-1, 1};

    private final UUID target;
    private final String targetName;
    private int coins = 0;
    private int lives = 0;

    public static void open(ServerPlayer player, UUID target, String name) {
        openGui(player, "Place Bounty", (id, inv) -> new BountyEditMenu(id, inv, player, target, name));
    }

    private BountyEditMenu(int id, Inventory inv, ServerPlayer viewer, UUID target, String name) {
        super(id, inv, viewer, 3);
        this.target = target;
        this.targetName = name;
        draw();
    }

    private ItemStack button(int delta) {
        String label = (delta > 0 ? "+" : "") + delta;
        return named(pane(delta > 0 ? "lime" : "red"),
                line(label, delta > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    @Override
    protected void draw() {
        Container c = getContainer();
        int maxCoins = Bounties.maxCoins(viewer);
        int maxLives = Bounties.maxLives(viewer);
        coins = Math.max(0, Math.min(coins, maxCoins));
        lives = Math.max(0, Math.min(lives, maxLives));

        ItemStack bg = filler(pane("gray"));
        for (int i = 0; i < 27; i++) c.setItem(i, bg.copy());

        ItemStack h = head(targetName);
        h.set(DataComponents.CUSTOM_NAME, line("Bounty on " + targetName, ChatFormatting.RED));
        c.setItem(4, h);

        if (maxCoins > 0) {
            for (int i = 0; i < COIN_SLOTS.length; i++) c.setItem(COIN_SLOTS[i], button(COIN_DELTAS[i]));
        }
        c.setItem(13, named(Items.GOLD_INGOT,
                line("Coins: " + coins, ChatFormatting.GOLD),
                line(MiniroundConfig.coins ? "You have " + maxCoins + " coins" : "Coins are disabled",
                        ChatFormatting.GRAY)));

        if (maxLives > 0) {
            for (int i = 0; i < LIFE_SLOTS.length; i++) c.setItem(LIFE_SLOTS[i], button(LIFE_DELTAS[i]));
        }
        Component lifeNote;
        if (!LifeSeries.available(viewer.level().getServer())) {
            lifeNote = line("Life Series not detected", ChatFormatting.RED);
        } else if (maxLives <= 0) {
            lifeNote = line("You need at least " + (MiniroundConfig.minLivesKept + 1) + " lives to bet lives", ChatFormatting.RED);
        } else {
            lifeNote = line("Max " + maxLives + " (you must keep " + MiniroundConfig.minLivesKept + ")", ChatFormatting.GRAY);
        }
        c.setItem(22, named(Items.TOTEM_OF_UNDYING, line("Lives: " + lives, ChatFormatting.GREEN), lifeNote));

        c.setItem(SLOT_CANCEL, named(Items.BARRIER, line("Cancel", ChatFormatting.RED)));
        ItemStack ok = named(Items.EMERALD, line("Place Bounty", ChatFormatting.GREEN),
                line("Reward for whoever kills " + targetName + ":", ChatFormatting.GRAY));
        ok.update(DataComponents.LORE, ItemLore.EMPTY, lore -> {
            java.util.ArrayList<Component> all = new java.util.ArrayList<>(lore.lines());
            all.add(coins > 0 || lives > 0
                    ? Bounties.reward(coins, lives)
                    : line("(nothing yet)", ChatFormatting.DARK_GRAY));
            all.add(line("Coins and lives are taken from you now.", ChatFormatting.DARK_GRAY));
            return new ItemLore(all);
        });
        c.setItem(SLOT_CONFIRM, ok);
    }

    @Override
    protected void onSlot(int slot, int button, ContainerInput type) {
        if (!MiniroundConfig.bounties) {
            switched = true;
            viewer.closeContainer();
            return;
        }
        if (!plain(type)) return;

        if (slot == SLOT_CANCEL) {
            switched = true;
            BountyBoardMenu.open(viewer);
            return;
        }
        if (slot == SLOT_CONFIRM) {
            String error = Bounties.place(viewer, target, targetName, coins, lives);
            if (error != null) {
                CoinAnimator.message(viewer, Component.literal(error).withStyle(ChatFormatting.RED));
                draw();
                return;
            }
            Sounds.play(viewer, net.minecraft.resources.Identifier.withDefaultNamespace("entity.experience_orb.pickup"), 1f, 1f);
            switched = true;
            viewer.closeContainer();
            return;
        }
        for (int i = 0; i < COIN_SLOTS.length; i++) {
            if (COIN_SLOTS[i] == slot) {
                if (Bounties.maxCoins(viewer) > 0) { coins += COIN_DELTAS[i]; draw(); }
                return;
            }
        }
        for (int i = 0; i < LIFE_SLOTS.length; i++) {
            if (LIFE_SLOTS[i] == slot) {
                if (Bounties.maxLives(viewer) > 0) { lives += LIFE_DELTAS[i]; draw(); }
                return;
            }
        }
    }
}
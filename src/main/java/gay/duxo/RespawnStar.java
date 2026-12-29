package gay.duxo.miniround;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

/**
 * The Respawn Star: a nether star marked with hidden custom data, so only the server needs the mod.
 * Right-click opens the Revive Menu.
 */
public final class RespawnStar {
    private static final String TAG = "miniround_respawn_star";

    private RespawnStar() {}

    public static ItemStack create(int count) {
        ItemStack stack = new ItemStack(Gui.item("nether_star"), count);
        CompoundTag data = new CompoundTag();
        data.putBoolean(TAG, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Respawn Star")
                .withStyle(Style.EMPTY.withItalic(false).withBold(true).withColor(ChatFormatting.GOLD)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Right click to revive somebody")
                .withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY)))));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    public static boolean isStar(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(TAG);
    }

    /** Gives the player stars, splitting into stacks of 64. Extra items drop at their feet. */
    public static void give(ServerPlayer player, int amount) {
        int left = amount;
        while (left > 0) {
            int n = Math.min(64, left);
            KitManager.giveStack(player, create(n));
            left -= n;
        }
    }

    /** UseItemCallback: right-click with a Respawn Star opens the Revive Menu. */
    public static InteractionResult onUse(Player player, Level level, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel)) return InteractionResult.PASS;
        if (!MiniroundConfig.respawnStar || !isStar(player.getItemInHand(hand))) return InteractionResult.PASS;

        ReviveMenu.open(sp);
        return InteractionResult.SUCCESS;
    }
}
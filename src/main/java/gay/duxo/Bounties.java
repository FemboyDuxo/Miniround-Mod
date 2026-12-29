package gay.duxo.miniround;

import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Rules for placing and claiming bounties. */
public final class Bounties {
    private Bounties() {}

    /** Most coins this player can put on a bounty (everything they have). */
    public static int maxCoins(ServerPlayer p) {
        if (!MiniroundConfig.coins) return 0;
        return Math.max(0, Coins.get(p));
    }

    /** Most lives this player can put on a bounty: their lives - 1, so they can never hit 0. */
    public static int maxLives(ServerPlayer p) {
        if (!LifeSeries.available(p.level().getServer())) return 0;
        return Math.max(0, LifeSeries.get(p) - MiniroundConfig.minLivesKept);
    }

    /** "250 coins" / "2 Lives" / "100 coins & 3 Lives", coloured like the board. */
    public static MutableComponent reward(int coins, int lives) {
        MutableComponent out = Component.empty();
        if (coins > 0) out.append(Component.literal(coins + " coins").withStyle(ChatFormatting.GOLD));
        if (coins > 0 && lives > 0) out.append(Component.literal(" & ").withStyle(ChatFormatting.RED));
        if (lives > 0) out.append(Component.literal(lives + (lives == 1 ? " Life" : " Lives")).withStyle(ChatFormatting.GREEN));
        return out;
    }

    /** @return null on success, otherwise the reason it failed. */
    public static String place(ServerPlayer poster, UUID target, String targetName, int coins, int lives) {
        MinecraftServer server = poster.level().getServer();
        if (!MiniroundConfig.bounties) return "Bounties are disabled.";
        if (target.equals(poster.getUUID())) return "You can't put a bounty on yourself.";
        if (coins <= 0 && lives <= 0) return "Choose an amount first.";
        if (coins > maxCoins(poster)) return "You don't have that many coins.";
        if (lives > maxLives(poster)) return "You can put at most " + maxLives(poster) + " lives (you must keep " + MiniroundConfig.minLivesKept + ").";

        if (coins > 0) Coins.add(poster, -coins);
        if (lives > 0) LifeSeries.remove(poster, lives);
        FracturedMinirounds.BOUNTIES.add(target, targetName, coins, lives);
        FracturedMinirounds.BOUNTIES.save();

        if (MiniroundConfig.bountyAnnouncements) server.getPlayerList().broadcastSystemMessage(
                Component.literal(poster.getScoreboardName() + " put a bounty on " + targetName + ": ")
                        .withStyle(ChatFormatting.RED)
                        .append(reward(coins, lives)),
                false);
        return null;
    }

    /** Server-wide message when a bounty is claimed (the payout itself happens in Rewards). */
    public static void announceClaim(ServerPlayer killer, BountyData.Bounty b) {
        if (!MiniroundConfig.bountyAnnouncements) return;
        killer.level().getServer().getPlayerList().broadcastSystemMessage(
                Component.literal(killer.getScoreboardName() + " claimed the bounty on " + b.name + ": ")
                        .withStyle(ChatFormatting.RED)
                        .append(reward(b.coins, b.lives)),
                false);
    }
}
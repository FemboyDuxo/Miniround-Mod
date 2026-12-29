package gay.duxo.miniround;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Everything a kill pays out, in one place:
 *   normal kill reward (round running, coins on)  +  the victim's bounty coins  ->  multiplied together,
 *   plus the bounty's lives. A final kill (eliminating a player on their last life) also steals all of the
 *   victim's coins, added on top without multipliers.
 */
public final class Rewards {
    private Rewards() {}

    public static void onDeath(LivingEntity victim, DamageSource source) {
        boolean victimIsPlayer = victim instanceof ServerPlayer;
        ServerPlayer killer = Killers.resolve(victim, source);
        if (killer == null || killer == victim) return;

        // 1. the normal kill reward
        int base = 0;
        if (Round.isActive() && MiniroundConfig.coins && (victimIsPlayer || MiniroundConfig.countMobKills)) {
            base += MiniroundConfig.killReward;
        }

        // 2. the bounty on the victim (adds to the kill reward)
        BountyData.Bounty bounty = null;
        if (victimIsPlayer && MiniroundConfig.bounties) {
            bounty = FracturedMinirounds.BOUNTIES.remove(victim.getUUID());
            if (bounty != null) {
                FracturedMinirounds.BOUNTIES.save();
                base += bounty.coins;
            }
        }

        // 3. final kill: steal the victim's coins (never multiplied)
        int stolen = 0;
        String stolenFrom = null;
        if (MiniroundConfig.coins && MiniroundConfig.finalKillSteal
                && victim instanceof ServerPlayer victimPlayer
                && FinalDeath.isFinalVictim(victim.getUUID())) {
            stolen = Math.max(0, Coins.get(victimPlayer));
            if (stolen > 0) {
                stolenFrom = victimPlayer.getScoreboardName();
                Coins.add(victimPlayer, -stolen, "to " + killer.getScoreboardName());
            }
        }

        // 4. pay out
        if (MiniroundConfig.coins) {
            if (base > 0 || stolen > 0) Coins.reward(killer, base, stolen, stolenFrom);
        } else if (base > 0) {
            Coins.add(killer, base); // coins system off: just pay the bounty coins as they are
        }
        if (bounty != null) {
            if (bounty.lives > 0) LifeSeries.add(killer, bounty.lives);
            Bounties.announceClaim(killer, bounty);
        }
    }
}
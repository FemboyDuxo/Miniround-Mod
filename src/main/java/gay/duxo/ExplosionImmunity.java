package gay.duxo.miniround;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Players on their final life (team lives_1) take no damage from explosions (TNT, creepers, end crystals,
 * beds, respawn anchors, fireworks...). The explosion's knockback is applied separately by the game and is
 * not affected, so they still get launched.
 */
public final class ExplosionImmunity {
    private ExplosionImmunity() {}

    /** ALLOW_DAMAGE listener: returning false cancels the damage only. */
    public static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        if (!MiniroundConfig.finalLifeExplosionImmunity) return true;
        if (!(entity instanceof ServerPlayer player)) return true;
        if (!source.is(DamageTypeTags.IS_EXPLOSION)) return true;
        return !Teams.isFinalLife(player);
    }
}
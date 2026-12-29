package gay.duxo.miniround;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Works out who gets credit for a kill.
 *  1. Direct kills (sword, arrow, TNT lit by a player, ...): the player named by the damage source.
 *  2. Indirect kills (knocked off a cliff, button-lit TNT after a fight, ...): the last player who
 *     damaged the victim within MiniroundConfig.indirectKillSeconds.
 */
public final class Killers {
    private record Hit(UUID attacker, int tick) {}

    private static final Map<UUID, Hit> LAST_HIT = new HashMap<>();

    private Killers() {}

    private static int now(LivingEntity e) {
        return e.level().getServer().getTickCount();
    }

    /** AFTER_DAMAGE listener: remember the last player who hurt each player. */
    public static void onDamage(LivingEntity entity, DamageSource source, float baseDamage,
                                float damageTaken, boolean blocked) {
        if (blocked || damageTaken <= 0) return;
        if (!(entity instanceof ServerPlayer victim)) return;
        if (!(source.getEntity() instanceof ServerPlayer attacker) || attacker == victim) return;
        LAST_HIT.put(victim.getUUID(), new Hit(attacker.getUUID(), now(victim)));
    }

    /** @return the player who should get credit for this death, or null. */
    public static ServerPlayer resolve(LivingEntity victim, DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer direct && direct != victim) return direct;

        if (!(victim instanceof ServerPlayer)) return null;
        int windowTicks = MiniroundConfig.indirectKillSeconds * 20;
        if (windowTicks <= 0) return null;

        Hit hit = LAST_HIT.get(victim.getUUID());
        if (hit == null || now(victim) - hit.tick() > windowTicks) return null;

        ServerPlayer attacker = victim.level().getServer().getPlayerList().getPlayer(hit.attacker());
        return attacker == victim ? null : attacker;
    }

    /** Must run AFTER every other death listener, so they can still read the record. */
    public static void clear(LivingEntity entity, DamageSource source) {
        LAST_HIT.remove(entity.getUUID());
    }
}
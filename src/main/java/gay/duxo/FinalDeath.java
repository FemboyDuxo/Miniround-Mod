package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Final deaths: a player on their last life (team lives_1) who would die is instead
 *   1. healed and allowed to fly with the knockback for a moment (KNOCKBACK_TICKS),
 *   2. frozen in place where they ended up (default 1 second),
 *   3. killed with the original damage source, so kill credit, death messages and
 *      Life Series all behave as normal.
 */
public final class FinalDeath {
    /** 4 ticks = 0.2 seconds of free knockback before the freeze. */
    private static final int KNOCKBACK_TICKS = 4;

    private static final class Frozen {
        final DamageSource source;
        final boolean prevNoGravity;
        int age = 0;            // ticks since the death was cancelled
        boolean frozen = false; // false = still being knocked back
        int frozenAge = 0;      // ticks since the freeze began
        double x, y, z;         // where the freeze began

        Frozen(ServerPlayer p, DamageSource source) {
            this.source = source;
            this.prevNoGravity = p.isNoGravity();
        }
    }

    private static final Map<UUID, Frozen> FROZEN = new HashMap<>();
    /** Players currently being killed by us, so the death listener lets it through. */
    private static final Set<UUID> FINALIZING = new HashSet<>();

    /** Players who are being eliminated right now (used for the final-kill multiplier). */
    private static final Set<UUID> FINAL_VICTIMS = new HashSet<>();
    /** Set when this final death ends the game; the win is recorded after the kill is paid out. */
    private static UUID pendingWinner = null;

    private FinalDeath() {}

    public static boolean isFinalVictim(UUID id) {
        return FINAL_VICTIMS.contains(id);
    }

    private static void markFinalDeath(ServerPlayer victim) {
        FINAL_VICTIMS.add(victim.getUUID());
        ServerPlayer winner = WinSequence.onFinalDeath(victim);
        pendingWinner = winner == null ? null : winner.getUUID();
    }

    /**
     * AFTER_DEATH listener, registered after the reward listener so the winner's last kill
     * isn't boosted by the win it just earned.
     */
    public static void afterDeath(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof ServerPlayer victim)) return;
        if (!FINAL_VICTIMS.remove(victim.getUUID())) return;
        if (pendingWinner == null) return;

        MinecraftServer server = victim.level().getServer();
        ServerPlayer winner = server.getPlayerList().getPlayer(pendingWinner);
        pendingWinner = null;
        if (winner != null && Round.isActive()) {
            Stats.recordWin(server, winner);
            WinFinish.start(server, winner); // title, then /miniround stop
        }
    }

    /** ALLOW_DEATH listener. Return false to cancel the death. */
    public static boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
        if (!(entity instanceof ServerPlayer victim)) return true;
        UUID id = victim.getUUID();
        if (FINALIZING.contains(id)) return true;

        // Already in the sequence (e.g. void damage): keep them alive.
        if (FROZEN.containsKey(id)) {
            heal(victim);
            return false;
        }

        if (!Teams.isFinalLife(victim)) return true;

        // A Totem of Undying in a hand saves them like normal: let vanilla pop it.
        if (hasTotem(victim, source)) return true;

        if (!MiniroundConfig.finalDeath || MiniroundConfig.finalDeathFreezeSeconds <= 0) {
            markFinalDeath(victim); // no freeze: this is the real death
            particles(victim);
            return true;
        }

        FROZEN.put(id, new Frozen(victim, source));
        heal(victim);
        return false;
    }

    /** Vanilla totems work from either hand, except against damage that bypasses invulnerability (void, /kill). */
    private static boolean hasTotem(ServerPlayer p, DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        return p.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || p.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
    }

    private static void heal(ServerPlayer p) {
        p.setHealth(p.getMaxHealth());
        p.clearFire();
    }

    public static void tick(MinecraftServer server) {
        if (FROZEN.isEmpty()) return;
        int freezeTicks = MiniroundConfig.finalDeathFreezeSeconds * 20;
        List<ServerPlayer> finished = new ArrayList<>();
        List<Frozen> finishedStates = new ArrayList<>();

        Iterator<Map.Entry<UUID, Frozen>> it = FROZEN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Frozen> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) { // logged out during the sequence
                it.remove();
                continue;
            }
            Frozen f = e.getValue();
            f.age++;
            heal(p); // Fabric may have set health to 1 when the death was cancelled

            if (!f.frozen) {
                // Phase 1: let the knockback carry them, then freeze wherever they are.
                if (f.age >= KNOCKBACK_TICKS) {
                    f.frozen = true;
                    f.x = p.getX();
                    f.y = p.getY();
                    f.z = p.getZ();
                    p.setNoGravity(true);
                    p.setDeltaMovement(Vec3.ZERO);
                }
                continue;
            }

            // Phase 2: frozen.
            f.frozenAge++;
            p.setDeltaMovement(Vec3.ZERO);
            if (p.distanceToSqr(f.x, f.y, f.z) > 0.01) snapBack(p, f);

            if (f.frozenAge >= freezeTicks) {
                it.remove();
                finished.add(p);
                finishedStates.add(f);
            }
        }
        for (int i = 0; i < finished.size(); i++) kill(finished.get(i), finishedStates.get(i));
    }

    private static void snapBack(ServerPlayer p, Frozen f) {
        MinecraftServer server = p.level().getServer();
        CommandSourceStack src = server.createCommandSourceStack()
                .withSuppressedOutput()
                .withLevel((ServerLevel) p.level());
        server.getCommands().performPrefixedCommand(src, String.format(Locale.ROOT,
                "tp %s %.5f %.5f %.5f", p.getScoreboardName(), f.x, f.y, f.z));
    }

    /** The soul burst that plays at the moment of a final death. */
    private static void particles(ServerPlayer p) {
        if (!MiniroundConfig.finalDeathParticles) return;
        MinecraftServer server = p.level().getServer();
        CommandSourceStack src = server.createCommandSourceStack()
                .withSuppressedOutput()
                .withLevel((ServerLevel) p.level());
        String pos = String.format(Locale.ROOT, "%.3f %.3f %.3f", p.getX(), p.getY(), p.getZ());
        server.getCommands().performPrefixedCommand(src,
                "particle minecraft:sculk_soul " + pos + " 0.5 0.5 0.5 0.1 100 force");
        server.getCommands().performPrefixedCommand(src,
                "particle minecraft:soul_fire_flame " + pos + " 1.5 1.5 1.5 0.1 100 force");
    }

    private static void kill(ServerPlayer p, Frozen f) {
        p.setNoGravity(f.prevNoGravity);
        FINALIZING.add(p.getUUID());
        try {
            markFinalDeath(p); // checked while the victim still counts as alive
            particles(p);
            p.setHealth(0.0F);
            p.die(f.source);
        } finally {
            FINALIZING.remove(p.getUUID());
        }
    }
}
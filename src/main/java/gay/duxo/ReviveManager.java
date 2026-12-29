package gay.duxo.miniround;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Reviving with a Respawn Star:
 *   1. The reviver confirms a head in the Revive Menu: one star is used up.
 *   2. The dead player gets the Select Kit menu. (A spectator can't click in menus, so for this short time they
 *      are moved next to the reviver, set to adventure mode and made invisible, immune and frozen.)
 *   3. When they pick a kit, harmless lightning strikes around the reviver for 5 seconds (default),
 *      starting slowly and speeding up, then a short pause and one last bolt as they come back.
 *   4. Then /lives set <player> 1, and the player is dropped 50 blocks above the reviver with slow falling
 *      and receives the kit they picked.
 * If the dead player leaves or never picks a kit (2 minutes), the revive is cancelled and the star given back.
 */
public final class ReviveManager {
    /** Ticks between bolts at the start and at the end: the strikes start slowly and speed up. */
    private static final int START_GAP = 20;
    private static final int END_GAP = 2;
    private static final int FINISH_DELAY = 2;          // ticks between "lives set" and the teleport
    private static final int CHOOSE_TIMEOUT_TICKS = 2400; // 2 minutes
    private static final int DROP_HEIGHT = 50;

    private enum Phase { CHOOSING, LIGHTNING }

    private static final class Session {
        final UUID reviver;
        final UUID target;
        final String targetName;
        final String reviverName;
        Phase phase = Phase.CHOOSING;
        int ticks = 0;
        int nextStrike = 1; // tick of the next lightning bolt
        Kit kit;
        ServerLevel level; // last known position of the reviver
        Vec3 pos;

        Session(ServerPlayer reviver, ServerPlayer target) {
            this.reviver = reviver.getUUID();
            this.target = target.getUUID();
            this.reviverName = reviver.getScoreboardName();
            this.targetName = target.getScoreboardName();
            this.level = (ServerLevel) reviver.level();
            this.pos = reviver.position();
        }
    }

    private static final Map<UUID, Session> BY_TARGET = new HashMap<>();

    private ReviveManager() {}

    // ---------------------------------------------------------------- starting

    public static void begin(ServerPlayer reviver, UUID targetId) {
        MinecraftServer server = reviver.level().getServer();
        ServerPlayer target = server.getPlayerList().getPlayer(targetId);

        if (target == null || !Teams.DEAD_1.equals(Teams.teamOf(target))) {
            CoinAnimator.message(reviver, Component.literal("That player can't be revived right now.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        if (BY_TARGET.containsKey(targetId)) {
            CoinAnimator.message(reviver, Component.literal(target.getScoreboardName() + " is already being revived.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        if (!consumeStar(reviver)) {
            CoinAnimator.message(reviver, Component.literal("You need a Respawn Star.").withStyle(ChatFormatting.RED));
            return;
        }

        Session s = new Session(reviver, target);
        BY_TARGET.put(targetId, s);
        prepareTarget(server, s);

        reviver.sendSystemMessage(Component.literal("Reviving " + s.targetName + "...").withStyle(ChatFormatting.GOLD));
        if (MiniroundConfig.reviveKitMenu && !FracturedMinirounds.KITS.isEmpty()) {
            target.sendSystemMessage(Component.literal(s.reviverName + " is reviving you! Pick a kit.")
                    .withStyle(ChatFormatting.GOLD));
            KitManager.beginSingle(target);
        } else {
            s.phase = Phase.LIGHTNING; // nothing to pick: straight to the lightning
        }
    }

    private static boolean consumeStar(ServerPlayer player) {
        if (player.getAbilities().instabuild) return true;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (RespawnStar.isStar(stack)) {
                stack.shrink(1);
                return true;
            }
        }
        return false;
    }

    /** Spectators can't click in menus, so park the dead player next to the reviver in a safe state. */
    private static void prepareTarget(MinecraftServer server, Session s) {
        String n = s.targetName;
        run(server, s.level, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", n, s.pos.x, s.pos.y, s.pos.z));
        run(server, s.level, "gamemode adventure " + n);
        run(server, s.level, "effect give " + n + " minecraft:resistance 3600 4 true");
        run(server, s.level, "effect give " + n + " minecraft:slowness 3600 255 true");
        run(server, s.level, "effect give " + n + " minecraft:invisibility 3600 0 true");
    }

    private static void clearEffects(MinecraftServer server, Session s) {
        run(server, s.level, "effect clear " + s.targetName + " minecraft:resistance");
        run(server, s.level, "effect clear " + s.targetName + " minecraft:slowness");
        run(server, s.level, "effect clear " + s.targetName + " minecraft:invisibility");
    }

    // ---------------------------------------------------------------- kit picked

    /**
     * Called when a player confirms a kit in the Select Kit menu.
     * @return true if they are being revived: the kit is kept for the end instead of being given now
     */
    public static boolean onKitChosen(ServerPlayer target, Kit kit) {
        Session s = BY_TARGET.get(target.getUUID());
        if (s == null || s.phase != Phase.CHOOSING) return false;
        s.kit = kit;
        s.phase = Phase.LIGHTNING;
        s.ticks = 0;
        s.nextStrike = 1;
        return true;
    }

    // ---------------------------------------------------------------- ticking

    public static void tick(MinecraftServer server) {
        if (BY_TARGET.isEmpty()) return;
        Iterator<Session> it = BY_TARGET.values().iterator();
        while (it.hasNext()) {
            Session s = it.next();

            ServerPlayer reviver = server.getPlayerList().getPlayer(s.reviver);
            if (reviver != null) {
                s.level = (ServerLevel) reviver.level();
                s.pos = reviver.position();
            }
            ServerPlayer target = server.getPlayerList().getPlayer(s.target);
            if (target == null) { // the dead player left
                cancel(server, s, reviver, "The player you were reviving left. Your Respawn Star was returned.");
                it.remove();
                continue;
            }

            s.ticks++;
            if (s.phase == Phase.CHOOSING) {
                if (s.ticks > CHOOSE_TIMEOUT_TICKS) {
                    cancel(server, s, reviver, s.targetName + " took too long to pick a kit. Your Respawn Star was returned.");
                    it.remove();
                }
                continue;
            }

            // lightning phase: sparse at first, then more and more bolts until the revive
            int total = MiniroundConfig.reviveLightningSeconds * 20;
            if (s.ticks <= total && s.ticks >= s.nextStrike) {
                strike(s);
                double progress = s.ticks / (double) total;
                int gap = (int) Math.round(START_GAP - (START_GAP - END_GAP) * progress * progress);
                s.nextStrike = s.ticks + Math.max(END_GAP, gap);
            }

            // after the barrage: a short silence, then one last bolt exactly where the player comes back
            int reviveAt = total + MiniroundConfig.revivePauseTicks;
            if (s.ticks == reviveAt) {
                spawnBolt(s, s.pos.x, s.pos.z);
                clearEffects(server, s);
                LifeSeries.set(target, 1); // /lives set <player> 1
            }
            if (s.ticks >= reviveAt + FINISH_DELAY) {
                complete(server, s, target);
                it.remove();
            }
        }
    }

    /** A bolt a few blocks from the reviver. Visual only: it hurts nobody and sets nothing on fire. */
    private static void strike(Session s) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble() * Math.PI * 2;
        double radius = 3 + random.nextDouble() * 5;
        spawnBolt(s, s.pos.x + Math.cos(angle) * radius, s.pos.z + Math.sin(angle) * radius);
    }

    private static void spawnBolt(Session s, double x, double z) {
        // Looked up by id: the EntityType.LIGHTNING_BOLT constant isn't available under that name in this version.
        @SuppressWarnings("unchecked")
        EntityType<LightningBolt> type = (EntityType<LightningBolt>) BuiltInRegistries.ENTITY_TYPE
                .getValue(Identifier.withDefaultNamespace("lightning_bolt"));
        LightningBolt bolt = new LightningBolt(type, s.level);
        bolt.setPos(x, s.pos.y, z);
        bolt.setVisualOnly(true);
        s.level.addFreshEntity(bolt);
    }

    private static void complete(MinecraftServer server, Session s, ServerPlayer target) {
        String n = s.targetName;
        run(server, s.level, "gamemode survival " + n);
        run(server, s.level, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", n, s.pos.x, s.pos.y + DROP_HEIGHT, s.pos.z));
        run(server, s.level, "effect give " + n + " minecraft:slow_falling 60 0 true");
        if (s.kit != null) KitManager.give(target, s.kit);

        server.getPlayerList().broadcastSystemMessage(
                Component.literal(n + " was revived by " + s.reviverName + "!").withStyle(ChatFormatting.GOLD), false);
    }

    /** Puts the dead player back as a spectator and gives the reviver their star back. */
    private static void cancel(MinecraftServer server, Session s, ServerPlayer reviver, String reviverMessage) {
        ServerPlayer target = server.getPlayerList().getPlayer(s.target);
        KitManager.cancelSingle(server, s.target);
        clearEffects(server, s);
        if (target != null) run(server, s.level, "gamemode spectator " + s.targetName);

        if (reviver != null) {
            RespawnStar.give(reviver, 1);
            reviver.sendSystemMessage(Component.literal(reviverMessage).withStyle(ChatFormatting.RED));
        }
    }

    // ---------------------------------------------------------------- helper

    private static void run(MinecraftServer server, ServerLevel level, String command) {
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput().withLevel(level);
        server.getCommands().performPrefixedCommand(src, command);
    }
}
package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Mace cooldown and damage limit.
 *
 * COOLDOWN: the moment a player attacks something with a mace, ALL their maces go on cooldown
 * (default 2 minutes, shown on the items like an ender pearl) and mace attacks are blocked until it ends.
 * The check happens at the moment of the attack, so swapping to the mace only for the hit
 * ("attribute swapping") and swapping straight back still triggers it.
 *
 * NERF: one mace hit can take at most mace_max_damage health off its victim (20 = 10 hearts).
 * Anything above that is given back right after the hit; a hit that would only kill because of the
 * extra damage doesn't kill.
 *
 * Players listed with /mace cooldown add <player> or /mace nerf add <player> are not affected by that part.
 */
public final class MaceLimiter {
    private static final Identifier MACE_GROUP = Identifier.withDefaultNamespace("mace");

    private record Snapshot(float health, int tick) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Players not affected by the cooldown / the nerf (UUID -> last known name). */
    private static final Map<UUID, String> COOLDOWN_EXEMPT = new LinkedHashMap<>();
    private static final Map<UUID, String> NERF_EXEMPT = new LinkedHashMap<>();

    /** Server tick at which each player may attack with a mace again. */
    private static final Map<UUID, Integer> READY_AT = new HashMap<>();
    /** Tick of each player's latest mace attack (so the damage events know a mace hit is happening). */
    private static final Map<UUID, Integer> MACE_ATTACK_TICK = new HashMap<>();
    /** Victim health just before a mace hit. */
    private static final Map<UUID, Snapshot> BEFORE_HIT = new HashMap<>();
    /** Health to put back on the next tick (the game can overwrite it when a death is cancelled). */
    private static final Map<UUID, Float> RESTORE = new HashMap<>();

    private MaceLimiter() {}

    // ---------------------------------------------------------------- exemptions (/mace)

    private static Map<UUID, String> list(String kind) {
        return kind.equals("cooldown") ? COOLDOWN_EXEMPT : NERF_EXEMPT;
    }

    /** @return true if something changed */
    public static boolean setExempt(String kind, ServerPlayer player, boolean exempt) {
        Map<UUID, String> map = list(kind);
        boolean changed = exempt
                ? map.put(player.getUUID(), player.getScoreboardName()) == null
                : map.remove(player.getUUID()) != null;
        if (changed) save();
        return changed;
    }

    public static List<String> exemptNames(String kind) {
        return new ArrayList<>(list(kind).values());
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("mace.json");
    }

    public static void load(MinecraftServer server) {
        COOLDOWN_EXEMPT.clear();
        NERF_EXEMPT.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            read(root, "cooldown", COOLDOWN_EXEMPT);
            read(root, "nerf", NERF_EXEMPT);
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load mace.json", e);
        }
    }

    private static void read(JsonObject root, String key, Map<UUID, String> out) {
        JsonObject o = root.getAsJsonObject(key);
        if (o == null) return;
        for (String uuid : o.keySet()) out.put(UUID.fromString(uuid), o.get(uuid).getAsString());
    }

    private static void save() {
        JsonObject root = new JsonObject();
        root.add("cooldown", write(COOLDOWN_EXEMPT));
        root.add("nerf", write(NERF_EXEMPT));
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(root, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save mace.json", e);
        }
    }

    private static JsonObject write(Map<UUID, String> map) {
        JsonObject o = new JsonObject();
        for (var e : map.entrySet()) o.addProperty(e.getKey().toString(), e.getValue());
        return o;
    }

    // ---------------------------------------------------------------- cooldown

    private static boolean isMace(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Gui.item("mace"));
    }

    private static boolean cooldownApplies(ServerPlayer p) {
        return MiniroundConfig.maceCooldown && !COOLDOWN_EXEMPT.containsKey(p.getUUID());
    }

    private static boolean nerfApplies(ServerPlayer p) {
        return MiniroundConfig.maceNerf && !NERF_EXEMPT.containsKey(p.getUUID());
    }

    /** AttackEntityCallback: runs when the attack packet arrives, with whatever is in the hand at that moment. */
    public static InteractionResult onAttack(Player player, Level level, InteractionHand hand,
                                             Entity target, EntityHitResult hit) {
        if (!(player instanceof ServerPlayer attacker) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        if (!isMace(attacker.getItemInHand(hand))) return InteractionResult.PASS;

        int now = serverLevel.getServer().getTickCount();
        UUID id = attacker.getUUID();

        if (cooldownApplies(attacker)) {
            Integer readyAt = READY_AT.get(id);
            if (readyAt != null && now < readyAt) { // still cooling down: the swing does nothing
                int seconds = (readyAt - now + 19) / 20;
                CoinAnimator.message(attacker, Component.literal("Your mace is on cooldown: "
                        + (seconds / 60) + ":" + String.format("%02d", seconds % 60)).withStyle(ChatFormatting.RED));
                return InteractionResult.FAIL;
            }
            int ticks = MiniroundConfig.maceCooldownSeconds * 20;
            if (ticks > 0) {
                READY_AT.put(id, now + ticks);
                // the visible overlay on every mace the player carries
                attacker.getCooldowns().addCooldown(MACE_GROUP, ticks);
                FracturedMinirounds.LOGGER.info("Mace cooldown started for {} ({} seconds)",
                        attacker.getScoreboardName(), MiniroundConfig.maceCooldownSeconds);
            }
        }

        MACE_ATTACK_TICK.put(id, now);
        return InteractionResult.PASS;
    }

    // ---------------------------------------------------------------- damage limit

    private static boolean isMaceHit(LivingEntity victim, DamageSource source, int now) {
        if (!(source.getEntity() instanceof ServerPlayer attacker)) return false;
        if (source.getDirectEntity() != attacker) return false; // melee only
        Integer tick = MACE_ATTACK_TICK.get(attacker.getUUID());
        return tick != null && tick == now && nerfApplies(attacker);
    }

    /** ALLOW_DAMAGE: remember how much health the victim has before a mace hit lands. */
    public static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
        int now = victim.level().getServer().getTickCount();
        if (isMaceHit(victim, source, now)) {
            BEFORE_HIT.put(victim.getUUID(), new Snapshot(victim.getHealth(), now));
        }
        return true;
    }

    /** AFTER_DAMAGE: the victim survived; give back anything above the limit. */
    public static void afterDamage(LivingEntity victim, DamageSource source, float baseDamage,
                                   float damageTaken, boolean blocked) {
        Snapshot before = BEFORE_HIT.remove(victim.getUUID());
        if (before == null || before.tick() != victim.level().getServer().getTickCount()) return;

        float limit = (float) MiniroundConfig.maceMaxDamage;
        float lost = before.health() - victim.getHealth();
        if (lost > limit) victim.setHealth(before.health() - limit);
    }

    /**
     * ALLOW_DEATH: if the hit only killed because of damage above the limit, the victim lives on
     * with the health they would have had. Registered before the final-death listener on purpose.
     */
    public static boolean allowDeath(LivingEntity victim, DamageSource source, float amount) {
        Snapshot before = BEFORE_HIT.remove(victim.getUUID());
        if (before == null || before.tick() != victim.level().getServer().getTickCount()) return true;

        float remaining = before.health() - (float) MiniroundConfig.maceMaxDamage;
        if (remaining <= 0) return true; // they would have died from the capped hit too

        victim.setHealth(remaining);
        RESTORE.put(victim.getUUID(), remaining);
        return false;
    }

    /**
     * The item overlay lives on the player's client and is lost when they respawn or rejoin, while our
     * own timer keeps running. Twice a second, put it back for anyone who should still be cooling down.
     */
    private static void keepOverlayInSync(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % 10 != 0 || READY_AT.isEmpty()) return;
        READY_AT.values().removeIf(readyAt -> readyAt <= now);

        ItemStack mace = new ItemStack(Gui.item("mace"));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Integer readyAt = READY_AT.get(p.getUUID());
            if (readyAt == null || !cooldownApplies(p)) continue;
            if (!p.getCooldowns().isOnCooldown(mace)) {
                p.getCooldowns().addCooldown(MACE_GROUP, readyAt - now);
            }
        }
    }

    public static void tick(MinecraftServer server) {
        keepOverlayInSync(server);
        if (!BEFORE_HIT.isEmpty()) {
            int now = server.getTickCount();
            BEFORE_HIT.values().removeIf(s -> now - s.tick() > 5); // hits that never finished
        }
        if (RESTORE.isEmpty()) return;
        for (var entry : RESTORE.entrySet()) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(entry.getKey()) instanceof LivingEntity living && living.isAlive()) {
                    living.setHealth(entry.getValue());
                    break;
                }
            }
        }
        RESTORE.clear();
    }
}
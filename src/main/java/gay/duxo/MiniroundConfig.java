package gay.duxo.miniround;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Every setting that can be changed in-game with /miniround config.
 * Saved to config/miniround/config.json. To add a setting: add a field, then add one line
 * to SETTINGS (the command, tab-complete, saving and loading all pick it up automatically).
 */
public final class MiniroundConfig {
    // ---- features on/off
    public static boolean coins = true;
    public static boolean bounties = true;
    public static boolean shop = true;
    public static boolean gifting = true;

    // ---- coins
    public static int killReward = 10;
    public static boolean countMobKills = false;
    public static boolean coinAnimation = true;
    public static int indirectKillSeconds = 10;

    public static boolean coinBar = true;

    // ---- multipliers
    public static boolean multipliers = true;
    public static double multiplierWin = 1.1;
    public static double multiplierWinStreak = 1.2;
    public static double multiplierFinalLife = 1.5;
    public static boolean finalKillSteal = true;

    // ---- shop
    public static int shopDefaultPrice = 10;

    // ---- bounties
    public static int minLivesKept = 1;
    public static boolean bountyAnnouncements = true;

    // ---- build competition
    public static int buildcompWinCoins = 50;

    // ---- respawn star
    public static boolean respawnStar = true;
    public static boolean reviveKitMenu = true;
    public static int reviveLightningSeconds = 5;
    public static int revivePauseTicks = 20;

    // ---- mace
    public static boolean maceCooldown = true;
    public static int maceCooldownSeconds = 120;
    public static boolean maceNerf = true;
    public static double maceMaxDamage = 20.0;

    // ---- rules
    public static boolean rules = true;

    // ---- reports
    public static boolean reports = true;
    public static int reportCooldownSeconds = 30;

    // ---- kits
    public static boolean kitClearInventory = false;

    // ---- final deaths / win sequence
    public static boolean finalDeath = true;
    public static boolean finalLifeExplosionImmunity = true;
    public static int finalDeathFreezeSeconds = 1;
    public static boolean finalDeathParticles = true;
    public static boolean winSequence = true;
    public static int winMinTps = 4;
    public static int winRecoverySeconds = 8;
    public static boolean winTitle = true;
    public static int winTitleDelayTicks = 20;
    public static boolean winAutoStop = true;
    public static int winStopDelaySeconds = 5;

    public static final class Setting {
        public final String name;
        public final String description;
        public final boolean isBool;
        public final boolean isDouble;
        public final int min;
        public final int max;
        public final double minD;
        public final double maxD;
        private final IntSupplier getter;
        private final IntConsumer setter;
        private final DoubleSupplier dGetter;
        private final DoubleConsumer dSetter;

        private Setting(String name, String description, boolean isBool, boolean isDouble,
                        int min, int max, double minD, double maxD,
                        IntSupplier getter, IntConsumer setter,
                        DoubleSupplier dGetter, DoubleConsumer dSetter) {
            this.name = name;
            this.description = description;
            this.isBool = isBool;
            this.isDouble = isDouble;
            this.min = min;
            this.max = max;
            this.minD = minD;
            this.maxD = maxD;
            this.getter = getter;
            this.setter = setter;
            this.dGetter = dGetter;
            this.dSetter = dSetter;
        }

        public int getInt() {
            return getter.getAsInt();
        }

        public void setInt(int value) {
            setter.accept(Math.max(min, Math.min(max, value)));
        }

        public double getDouble() {
            return dGetter.getAsDouble();
        }

        public void setDouble(double value) {
            dSetter.accept(Math.max(minD, Math.min(maxD, value)));
        }

        /** "true"/"false" or the number. */
        public String display() {
            if (isDouble) return Fmt.num(getDouble());
            return isBool ? String.valueOf(getInt() != 0) : String.valueOf(getInt());
        }
    }

    private static Setting bool(String name, String desc, BooleanSupplier get, Consumer<Boolean> set) {
        return new Setting(name, desc, true, false, 0, 1, 0, 0,
                () -> get.getAsBoolean() ? 1 : 0, v -> set.accept(v != 0), null, null);
    }

    private static Setting num(String name, String desc, int min, int max, IntSupplier get, IntConsumer set) {
        return new Setting(name, desc, false, false, min, max, 0, 0, get, set, null, null);
    }

    private static Setting dbl(String name, String desc, double min, double max, DoubleSupplier get, DoubleConsumer set) {
        return new Setting(name, desc, false, true, 0, 0, min, max, null, null, get, set);
    }

    public static final List<Setting> SETTINGS = List.of(
            bool("coins", "Coins system (kill rewards, scoring, coin bounties)", () -> coins, v -> coins = v),
            bool("bounties", "Bounty board", () -> bounties, v -> bounties = v),
            bool("shop", "Shop", () -> shop, v -> shop = v),
            bool("gifting", "/miniround coins gift", () -> gifting, v -> gifting = v),
            num("kill_reward", "Coins for killing a player (0 = none)", 0, 1_000_000, () -> killReward, v -> killReward = v),
            bool("count_mob_kills", "Also pay the kill reward for killing mobs", () -> countMobKills, v -> countMobKills = v),
            num("indirect_kill_seconds", "Credit the last attacker for deaths within this many seconds (falls, button TNT...). 0 = off", 0, 600, () -> indirectKillSeconds, v -> indirectKillSeconds = v),
            bool("coin_animation", "Animated coin counter on the action bar", () -> coinAnimation, v -> coinAnimation = v),
            bool("coin_bar", "Keep the coins counter showing on the action bar all the time", () -> coinBar, v -> coinBar = v),
            bool("multipliers", "Coin multipliers (wins, win streaks, final life, final kills, custom)", () -> multipliers, v -> multipliers = v),
            dbl("multiplier_win", "Multiplier per win (stacks: 3 wins = this x this x this)", 0.1, 100, () -> multiplierWin, v -> multiplierWin = v),
            dbl("multiplier_win_streak", "Multiplier per win in the current streak (stacks)", 0.1, 100, () -> multiplierWinStreak, v -> multiplierWinStreak = v),
            dbl("multiplier_final_life", "Multiplier while the player is on their final life", 0.1, 100, () -> multiplierFinalLife, v -> multiplierFinalLife = v),
            bool("final_kill_steal", "A final kill steals all of the victim's coins (not affected by multipliers)", () -> finalKillSteal, v -> finalKillSteal = v),
            num("shop_default_price", "Price of an item newly added to the shop", 1, 1_000_000, () -> shopDefaultPrice, v -> shopDefaultPrice = v),
            num("min_lives_kept", "Lives a player must keep when putting lives on a bounty", 1, 100, () -> minLivesKept, v -> minLivesKept = v),
            bool("bounty_announcements", "Server-wide messages when bounties are placed/claimed", () -> bountyAnnouncements, v -> bountyAnnouncements = v),
            num("buildcomp_win_coins", "Coins the winning build team splits between its builders", 0, 100000, () -> buildcompWinCoins, v -> buildcompWinCoins = v),
            bool("respawn_star", "Respawn Stars can be used to revive players", () -> respawnStar, v -> respawnStar = v),
            bool("revive_kit_menu", "A revived player picks a kit (Select Kit menu) before coming back", () -> reviveKitMenu, v -> reviveKitMenu = v),
            num("revive_lightning_seconds", "How long the lightning builds up before a player is revived", 1, 60, () -> reviveLightningSeconds, v -> reviveLightningSeconds = v),
            num("revive_pause_ticks", "Silent pause after the lightning build-up, before the final bolt and the revive (20 = 1 second)", 0, 200, () -> revivePauseTicks, v -> revivePauseTicks = v),
            bool("mace_cooldown", "Maces go on cooldown after a hit (see /mace cooldown)", () -> maceCooldown, v -> maceCooldown = v),
            num("mace_cooldown_seconds", "How long a mace is on cooldown after hitting something (120 = 2 minutes)", 0, 3600, () -> maceCooldownSeconds, v -> maceCooldownSeconds = v),
            bool("mace_nerf", "Limit how much damage one mace hit can do (see /mace nerf)", () -> maceNerf, v -> maceNerf = v),
            dbl("mace_max_damage", "Most health one mace hit can take off (20 = 10 hearts)", 1, 1000, () -> maceMaxDamage, v -> maceMaxDamage = v),
            bool("rules", "/rules chest", () -> rules, v -> rules = v),
            bool("reports", "/miniround report", () -> reports, v -> reports = v),
            num("report_cooldown_seconds", "Seconds a player must wait between reports (0 = none)", 0, 3600, () -> reportCooldownSeconds, v -> reportCooldownSeconds = v),
            bool("kit_clear_inventory", "Clear a player's inventory right before they receive their kit", () -> kitClearInventory, v -> kitClearInventory = v),
            bool("final_life_explosion_immunity", "Players on their final life (team lives_1) take no explosion damage, only the knockback", () -> finalLifeExplosionImmunity, v -> finalLifeExplosionImmunity = v),
            bool("final_death", "Heal + freeze players on their last life before they really die", () -> finalDeath, v -> finalDeath = v),
            num("final_death_freeze_seconds", "How long the final-death freeze lasts (0 = no freeze)", 0, 10, () -> finalDeathFreezeSeconds, v -> finalDeathFreezeSeconds = v),
            bool("final_death_particles", "Soul particle burst when a final death happens", () -> finalDeathParticles, v -> finalDeathParticles = v),
            bool("win_sequence", "Slow-motion win sequence when only one player is left", () -> winSequence, v -> winSequence = v),
            num("win_min_tps", "Lowest tick rate during the win sequence", 1, 19, () -> winMinTps, v -> winMinTps = v),
            num("win_recovery_seconds", "Seconds the tick rate takes to climb back to 20", 1, 120, () -> winRecoverySeconds, v -> winRecoverySeconds = v),
            bool("win_title", "Show \"<Player> Won the Miniround!\" when someone wins", () -> winTitle, v -> winTitle = v),
            num("win_title_delay_ticks", "Ticks to wait before the win title shows (so it isn't overwritten by other mods' titles)", 0, 400, () -> winTitleDelayTicks, v -> winTitleDelayTicks = v),
            bool("win_auto_stop", "Run /miniround stop automatically after a win", () -> winAutoStop, v -> winAutoStop = v),
            num("win_stop_delay_seconds", "Seconds after the win sequence ends before the round is stopped", 0, 120, () -> winStopDelaySeconds, v -> winStopDelaySeconds = v)
    );

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private MiniroundConfig() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("miniround").resolve("config.json");
    }

    public static void load() {
        Path f = file();
        if (!Files.exists(f)) {
            save();
            return;
        }
        try (Reader r = Files.newBufferedReader(f)) {
            applyJson(GSON.fromJson(r, JsonObject.class));
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to load config.json", e);
        }
        save(); // writes any newly added settings into the file
    }

    /** Every setting and its current value, as JSON (config.json and presets use this format). */
    public static JsonObject toJson() {
        JsonObject o = new JsonObject();
        for (Setting s : SETTINGS) {
            if (s.isDouble) o.addProperty(s.name, s.getDouble());
            else if (s.isBool) o.addProperty(s.name, s.getInt() != 0);
            else o.addProperty(s.name, s.getInt());
        }
        return o;
    }

    /** Applies every setting found in the JSON (others are left alone). @return how many were applied */
    public static int applyJson(JsonObject o) {
        int applied = 0;
        for (Setting s : SETTINGS) {
            if (!o.has(s.name)) continue;
            if (s.isDouble) s.setDouble(o.get(s.name).getAsDouble());
            else s.setInt(s.isBool ? (o.get(s.name).getAsBoolean() ? 1 : 0) : o.get(s.name).getAsInt());
            applied++;
        }
        return applied;
    }

    public static void save() {
        JsonObject o = toJson();
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(o, w);
            }
        } catch (Exception e) {
            FracturedMinirounds.LOGGER.error("Failed to save config.json", e);
        }
    }
}
package gay.duxo.miniround;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Round state, flags and kill rewards. The reward amount is MiniroundConfig.killReward. */
public final class Round {
    /** Flags accepted by /miniround start (written as --name). Add new ones here. */
    public static final List<String> KNOWN_FLAGS = List.of("kits", "nokit", "buildcomp");
    /** Flags that need a number: --buildcomp:30 */
    public static final Set<String> VALUE_FLAGS = Set.of("buildcomp");

    private static boolean active = false;
    private static final Set<String> FLAGS = new LinkedHashSet<>();
    private static final Map<String, Integer> VALUES = new HashMap<>();

    private Round() {}

    public static boolean isActive() {
        return active;
    }

    public static boolean hasFlag(String flag) {
        return FLAGS.contains(flag);
    }

    /** The number given to a value flag, e.g. 30 for --buildcomp:30. */
    public static int value(String flag) {
        return VALUES.getOrDefault(flag, 0);
    }

    public static Set<String> flags() {
        return FLAGS;
    }

    public static void start(MinecraftServer server, Set<String> flags, Map<String, Integer> values) {
        WinFinish.cancel();
        LivesTeams.clearNaughty(server);
        if (MiniroundConfig.coins) Coins.resetAll(server);
        FLAGS.clear();
        FLAGS.addAll(flags);
        VALUES.clear();
        VALUES.putAll(values);
        active = true;

        if (hasFlag("nokit")) {
            KitManager.end(server); // --nokit: no kit, no menu, not even for late joiners
        } else {
            KitManager.begin(server, hasFlag("kits")); // --kits: pick a kit; otherwise everyone gets the kit in slot 1
        }

        // --buildcomp:<minutes>: asked after the kit menu (if there is one)
        if (hasFlag("buildcomp")) BuildComp.begin(server, value("buildcomp"));
        else BuildComp.end(server);
    }

    public static void stop(MinecraftServer server) {
        WinFinish.cancel();
        active = false;
        FLAGS.clear();
        VALUES.clear();
        KitManager.end(server);
        BuildComp.end(server);
        LivesTeams.clearNaughty(server);
    }
}
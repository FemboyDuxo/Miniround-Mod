package gay.duxo.miniround;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** Player reports: cooldown handling and delivery to online ops. */
public final class Reports {
    private static final Map<UUID, Long> LAST_REPORT = new HashMap<>();

    private Reports() {}

    /** Seconds the player still has to wait before reporting again (0 = they can report now). */
    public static int cooldownLeft(ServerPlayer p) {
        Long last = LAST_REPORT.get(p.getUUID());
        if (last == null || MiniroundConfig.reportCooldownSeconds <= 0) return 0;
        long left = MiniroundConfig.reportCooldownSeconds * 1000L - (System.currentTimeMillis() - last);
        return left <= 0 ? 0 : (int) Math.ceil(left / 1000.0);
    }

    public static void submit(ServerPlayer reporter, UUID targetId, String targetName, String reason) {
        if (!MiniroundConfig.reports) return;
        int wait = cooldownLeft(reporter);
        if (wait > 0) {
            reporter.sendSystemMessage(Component.literal("Please wait " + wait + "s before reporting again.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        LAST_REPORT.put(reporter.getUUID(), System.currentTimeMillis());

        MinecraftServer server = reporter.level().getServer();
        Component message = Component.literal(reporter.getScoreboardName() + " has reported " + targetName)
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal("\nReason: " + reason).withStyle(ChatFormatting.GRAY));

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) p.sendSystemMessage(message);
        }
        FracturedMinirounds.LOGGER.info("[Report] {} reported {} - Reason: {}",
                reporter.getScoreboardName(), targetName, reason);

        reporter.sendSystemMessage(Component.literal("Your report on " + targetName + " was sent to the staff.")
                .withStyle(ChatFormatting.GREEN));
    }
}
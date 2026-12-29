package gay.duxo.miniround;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Build teams (/build team ...). Teams live in memory for the length of the competition.
 * Every method returns an error message, or null when it worked (the players are told by the method itself).
 */
public final class BuildTeams {
    public static final class Team {
        public final String name;
        public UUID owner;
        public final LinkedHashMap<UUID, String> members = new LinkedHashMap<>();
        public ServerLevel homeLevel;
        public Vec3 home;
        public float yaw;
        public float pitch;

        Team(String name, ServerPlayer owner) {
            this.name = name;
            this.owner = owner.getUUID();
            this.members.put(owner.getUUID(), owner.getScoreboardName());
        }

        public boolean hasHome() {
            return homeLevel != null && home != null;
        }
    }

    private record Invite(String teamKey, long expiresAtNanos) {}

    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    private static final long INVITE_LIFETIME_NANOS = 60_000_000_000L;

    private static final Map<String, Team> TEAMS = new LinkedHashMap<>();     // lower-case name -> team
    private static final Map<UUID, String> TEAM_OF = new HashMap<>();         // member -> team key
    private static final Map<UUID, Invite> INVITES = new HashMap<>();         // invited player -> invite

    private BuildTeams() {}

    public static void reset() {
        TEAMS.clear();
        TEAM_OF.clear();
        INVITES.clear();
    }

    public static List<Team> all() {
        return new ArrayList<>(TEAMS.values());
    }

    public static Team byKey(String key) {
        return TEAMS.get(key);
    }

    public static Team teamOf(UUID player) {
        String key = TEAM_OF.get(player);
        return key == null ? null : TEAMS.get(key);
    }

    private static void tell(MinecraftServer server, UUID player, String text, ChatFormatting color) {
        ServerPlayer p = server.getPlayerList().getPlayer(player);
        if (p != null) p.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    private static void tellTeam(MinecraftServer server, Team team, String text) {
        for (UUID id : team.members.keySet()) tell(server, id, text, ChatFormatting.AQUA);
    }

    // ---------------------------------------------------------------- commands

    public static String create(ServerPlayer p, String name) {
        if (!BuildComp.isCompeting(p.getUUID())) return "Only players who joined the build competition can make a team.";
        if (teamOf(p.getUUID()) != null) return "You are already in a team. Use /build team leave first.";
        if (!VALID_NAME.matcher(name).matches()) return "Team names can use letters, numbers, - and _ (max 24 characters).";
        String key = name.toLowerCase(Locale.ROOT);
        if (TEAMS.containsKey(key)) return "A team called '" + name + "' already exists.";

        TEAMS.put(key, new Team(name, p));
        TEAM_OF.put(p.getUUID(), key);
        p.sendSystemMessage(Component.literal("Created team " + name + ". Invite people with /build team invite <player>"
                + " and set your base with /build team sethome.").withStyle(ChatFormatting.GREEN));
        return null;
    }

    public static String invite(ServerPlayer owner, ServerPlayer target) {
        Team team = teamOf(owner.getUUID());
        if (team == null) return "You aren't in a team.";
        if (!team.owner.equals(owner.getUUID())) return "Only the team owner can invite people.";
        if (target == owner) return "You can't invite yourself.";
        if (!BuildComp.isCompeting(target.getUUID())) return target.getScoreboardName() + " didn't join the build competition.";
        if (teamOf(target.getUUID()) != null) return target.getScoreboardName() + " is already in a team.";

        INVITES.put(target.getUUID(), new Invite(team.name.toLowerCase(Locale.ROOT), System.nanoTime() + INVITE_LIFETIME_NANOS));
        owner.sendSystemMessage(Component.literal("Invited " + target.getScoreboardName() + " to " + team.name + ".")
                .withStyle(ChatFormatting.GREEN));
        target.sendSystemMessage(Component.literal(owner.getScoreboardName() + " invited you to the team " + team.name
                + ". Type /build team accept to join (60 seconds).").withStyle(ChatFormatting.GOLD));
        return null;
    }

    public static String accept(ServerPlayer p) {
        Invite invite = INVITES.remove(p.getUUID());
        if (invite == null || System.nanoTime() > invite.expiresAtNanos()) return "You have no team invite (or it ran out).";
        Team team = TEAMS.get(invite.teamKey());
        if (team == null) return "That team doesn't exist any more.";
        if (teamOf(p.getUUID()) != null) return "You are already in a team.";
        if (!BuildComp.isCompeting(p.getUUID())) return "Only players who joined the build competition can join a team.";

        team.members.put(p.getUUID(), p.getScoreboardName());
        TEAM_OF.put(p.getUUID(), invite.teamKey());
        tellTeam(p.level().getServer(), team, p.getScoreboardName() + " joined the team " + team.name + ".");
        return null;
    }

    public static String leave(ServerPlayer p) {
        Team team = teamOf(p.getUUID());
        if (team == null) return "You aren't in a team.";
        MinecraftServer server = p.level().getServer();

        removeMember(team, p.getUUID());
        p.sendSystemMessage(Component.literal("You left the team " + team.name + ".").withStyle(ChatFormatting.YELLOW));
        if (!team.members.isEmpty()) {
            tellTeam(server, team, p.getScoreboardName() + " left the team."
                    + (team.owner != p.getUUID() ? "" : ""));
        }
        return null;
    }

    public static String kick(ServerPlayer owner, String memberName) {
        Team team = teamOf(owner.getUUID());
        if (team == null) return "You aren't in a team.";
        if (!team.owner.equals(owner.getUUID())) return "Only the team owner can kick people.";

        UUID target = null;
        for (var e : team.members.entrySet()) {
            if (e.getValue().equalsIgnoreCase(memberName)) target = e.getKey();
        }
        if (target == null) return memberName + " isn't in your team.";
        if (target.equals(owner.getUUID())) return "You can't kick yourself. Use /build team leave.";

        MinecraftServer server = owner.level().getServer();
        String name = team.members.get(target);
        removeMember(team, target);
        tell(server, target, "You were kicked from the team " + team.name + ".", ChatFormatting.RED);
        tellTeam(server, team, name + " was kicked from the team.");
        return null;
    }

    /** The team home is where the owner stands. */
    public static String setHome(ServerPlayer owner) {
        Team team = teamOf(owner.getUUID());
        if (team == null) return "You aren't in a team.";
        if (!team.owner.equals(owner.getUUID())) return "Only the team owner can set the team home.";

        team.homeLevel = (ServerLevel) owner.level();
        team.home = owner.position();
        team.yaw = owner.getYRot();
        team.pitch = owner.getXRot();
        tellTeam(owner.level().getServer(), team, "The team home was set by " + owner.getScoreboardName() + ".");
        return null;
    }

    /** Teleports a judge to the team's home. */
    public static String teleportToHome(ServerPlayer judge, Team team) {
        if (!team.hasHome()) return "The team " + team.name + " hasn't set a home yet.";
        MinecraftServer server = judge.level().getServer();
        CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput().withLevel(team.homeLevel);
        server.getCommands().performPrefixedCommand(src, String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f %.1f %.1f",
                judge.getScoreboardName(), team.home.x, team.home.y, team.home.z, team.yaw, team.pitch));
        return null;
    }

    /** Removes a member; the owner leaving hands the team to the next member, or deletes an empty team. */
    private static void removeMember(Team team, UUID member) {
        team.members.remove(member);
        TEAM_OF.remove(member);
        String key = team.name.toLowerCase(Locale.ROOT);
        if (team.members.isEmpty()) {
            TEAMS.remove(key);
        } else if (team.owner.equals(member)) {
            team.owner = team.members.keySet().iterator().next();
        }
    }
}
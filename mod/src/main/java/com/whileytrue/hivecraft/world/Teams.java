package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Who is on which team, and what a team is called and coloured.
 *
 * The game's teams are the ones the host listed when the game was set up ("teams" in the world's setup),
 * and the team of the defeated where the setup has one. Each has a number, 1 to 5 as the host listed them
 * and 0 for the defeated, and an id made from that number alone, so a team has its id before it has a
 * player and keeps it whoever joins or leaves. Which player is on which is kept with the world
 * ({@link TeamRoster}).
 *
 * In a world with teams nobody plays without one: a player is on a team or is a spectator. A player who
 * comes online on neither is placed at once, and looked at again every second:
 *
 *   a place kept    a player the setup keeps a place for on a team ("reserved_for"), or names as its
 *                   leader, goes to that team, however full it is
 *   the rule        anyone else goes by the setup's rule for new players: the team with the fewest
 *                   players ("smallest"), one at random ("random"), the one they pick ("choose":
 *                   /hivecraft join) or the one the host picks ("host": /hivecraft team set)
 *   the limits      only a team with room takes a new player: fewer players than the most a team may
 *                   have, counting the places it still keeps, while the game has fewer than the most it
 *                   may have. The team of the defeated is never one of them
 *   no room         with no team to go to, the player becomes a spectator if the game has room for one
 *
 * A player still on neither (they have yet to pick, the host has, or the game is full) is held where they
 * stand, as the whole game is held at its start (WorldStart), and reads above the hotbar what is waited
 * for. A spectator is kept in the game's spectator mode, and is given the world's own mode again when put
 * on a team. Someone an operator put in spectator mode by hand is left alone while they stay in it.
 *
 *   /hivecraft join <team>                      a player with no team picks one, where the rule is "choose"
 *   /hivecraft team                             the host: the teams and their players
 *   /hivecraft team set <players> <team>        the host: puts players on the team of that number
 *   /hivecraft team spectate <players>          the host: makes players spectators
 *
 * The host is held to the same limits. There is no taking a player off every team: they go to another, or
 * become a spectator.
 *
 * A world that was not set up has no teams, and each of its players is on their FTB Teams team (the
 * party, or the player's own team of one), reached by name: FTB Teams is no build dependency. Without FTB
 * Teams such a player is a team of their own. So is, for the team chest and the projector limit, a player
 * of a world with teams who is on none.
 */
public final class Teams {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** The number of the team of the defeated. */
    public static final int DEFEATED = 0;
    private static final int LOOK_EVERY = 20; // ticks between one look at who is on no team and the next

    /**
     * One of the game's teams.
     *
     * @param number     1 to 5 as the host listed them; 0 is the team of the defeated
     * @param colourName the colour as the setup names it ("red", "light_purple")
     * @param colour     the same as 0xRRGGBB
     * @param hive       whether the team may have a hive
     * @param reserved   the players a place is kept for, its named leader among them, in lower case
     */
    public record Team(int number, UUID id, String name, String colourName, int colour, boolean hive, Set<String> reserved) {
    }

    /**
     * What the setup says of joining.
     *
     * @param maxPlayers    the most players on all the teams together
     * @param maxPerTeam    the most players on one team
     * @param newPlayers    where a new player goes: "smallest", "random", "choose" or "host"
     * @param maxSpectators the most spectators; 0 = none are allowed
     */
    private record Rules(int maxPlayers, int maxPerTeam, String newPlayers, int maxSpectators) {
    }

    private static final Rules NO_RULES = new Rules(Integer.MAX_VALUE, Integer.MAX_VALUE, "smallest", 0);
    private static volatile List<Team> teams = List.of(); // read by the game's own thread and a client's
    private static volatile Rules rules = NO_RULES;

    private Teams() {
    }

    public static void started(MinecraftServer server) {
        String setup = HiveWorldData.get(server).setup();
        teams = List.copyOf(read(setup));
        rules = teams.isEmpty() ? NO_RULES : rules(setup);
    }

    public static void stopped() {
        teams = List.of();
        rules = NO_RULES;
    }

    /** The id of the team with this number: the same in every world, and before the team has a player. */
    public static UUID id(int number) {
        return UUID.nameUUIDFromBytes(("hivecraft:team:" + number).getBytes(StandardCharsets.UTF_8));
    }

    /** The teams a setup lists, in the order of their numbers; none for a world that was not set up. */
    static List<Team> read(String setup) {
        List<Team> found = new ArrayList<>();
        if (setup.isEmpty()) return found;
        try {
            JsonObject section = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("teams");
            if (section == null) return found;
            if (section.has("defeated_team") && section.get("defeated_team").isJsonObject()) {
                found.add(team(DEFEATED, section.getAsJsonObject("defeated_team"), "Defeated"));
            }
            if (section.has("teams") && section.get("teams").isJsonArray()) {
                int number = 0;
                for (JsonElement entry : section.getAsJsonArray("teams")) {
                    number++;
                    JsonObject team = entry.getAsJsonObject();
                    // a setup from before teams were numbered has them in order
                    int given = team.has("team") ? team.get("team").getAsInt() : number;
                    found.add(team(given, team, "Team " + given));
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read the teams of the world's setup, so the game has none", e);
            found.clear();
        }
        return found;
    }

    private static Team team(int number, JsonObject from, String unnamed) {
        String name = from.has("name") ? from.get("name").getAsString().trim() : "";
        String colourName = from.has("colour") ? from.get("colour").getAsString() : "";
        ChatFormatting colour = ChatFormatting.getByName(colourName);
        UUID id = id(number);
        int rgb = colour != null && colour.getColor() != null ? colour.getColor() : worked(id);
        boolean hive = from.has("hive") && from.get("hive").getAsBoolean();
        Set<String> reserved = new LinkedHashSet<>();
        if (number != DEFEATED) {
            if (from.has("reserved_for") && from.get("reserved_for").isJsonArray()) {
                from.getAsJsonArray("reserved_for").forEach(player -> reserved.add(player.getAsString().trim().toLowerCase(Locale.ROOT)));
            }
            String leader = from.has("leader") ? from.get("leader").getAsString().trim().toLowerCase(Locale.ROOT) : "";
            if (!leader.equals("random")) reserved.add(leader); // "random" = no leader was named
            reserved.remove("");
        }
        return new Team(number, id, name.isEmpty() ? unnamed : name, colourName, rgb, hive, Set.copyOf(reserved));
    }

    /** What a setup says of joining. A setup that leaves a limit out has none, and its new players go to the smallest team. */
    private static Rules rules(String setup) {
        try {
            JsonObject section = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("teams");
            String newPlayers = section.has("new_players") ? section.get("new_players").getAsString() : NO_RULES.newPlayers();
            boolean spectators = section.has("spectators") && section.get("spectators").getAsBoolean();
            return new Rules(number(section, "max_players", Integer.MAX_VALUE), number(section, "max_players_per_team", Integer.MAX_VALUE),
                    newPlayers, spectators ? number(section, "max_starting_spectators", 0) : 0);
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read how players join in the world's setup, so its teams have no limits", e);
            return NO_RULES;
        }
    }

    private static int number(JsonObject from, String name, int fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }

    /** The game's teams; none in a world that was not set up. */
    public static List<Team> all() {
        return teams;
    }

    /** The game's team of this number, or null. */
    public static Team byNumber(int number) {
        for (Team team : teams) {
            if (team.number() == number) return team;
        }
        return null;
    }

    /** The game's team of this id, or null: an FTB Teams team, or a player alone, is none of them. */
    public static Team byId(UUID id) {
        for (Team team : teams) {
            if (team.id().equals(id)) return team;
        }
        return null;
    }

    /** The team a player belongs to: the game's team they are on, else the FTB Teams team, else the player alone. */
    public static UUID of(Player player) {
        MinecraftServer server = player.getServer();
        if (server != null && !teams.isEmpty()) {
            Team team = byNumber(TeamRoster.get(server).teamOf(player.getUUID()));
            if (team != null) return team.id();
        }
        try {
            Object manager = manager();
            if (manager != null) {
                Method find = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamForPlayerID", UUID.class);
                Optional<?> team = (Optional<?>) find.invoke(manager, player.getUUID());
                if (team.isPresent()) {
                    return (UUID) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getTeamId").invoke(team.get());
                }
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            // no FTB Teams, or a changed one: every player is a team
        }
        return player.getUUID();
    }

    /** What the team is called: the game's name for it, its FTB Teams name, or the name of the player who is the team; "" if none is known. */
    public static String name(MinecraftServer server, UUID team) {
        Team ours = byId(team);
        if (ours != null) return ours.name();
        try {
            Object found = team(team);
            if (found != null) {
                Component name = (Component) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getName").invoke(found);
                return name.getString();
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            // as in of()
        }
        Player alone = server.getPlayerList().getPlayer(team);
        if (alone != null) return alone.getGameProfile().getName();
        if (server.getProfileCache() == null) return "";
        return server.getProfileCache().get(team).map(profile -> profile.getName()).orElse("");
    }

    /** The team's colour as 0xRRGGBB: the game's colour for it, its FTB Teams colour, or one worked out from its id, the same every time. */
    public static int colour(UUID team) {
        Team ours = byId(team);
        if (ours != null) return ours.colour();
        try {
            Object found = team(team);
            if (found != null) {
                Object property = Class.forName("dev.ftb.mods.ftbteams.api.property.TeamProperties").getField("COLOR").get(null);
                Method get = Class.forName("dev.ftb.mods.ftbteams.api.Team")
                        .getMethod("getProperty", Class.forName("dev.ftb.mods.ftbteams.api.property.TeamProperty"));
                Object colour = get.invoke(found, property);
                return (Integer) colour.getClass().getMethod("rgb").invoke(colour) & 0xFFFFFF;
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException | NullPointerException e) {
            // as in of()
        }
        return worked(team);
    }

    private static int worked(UUID team) {
        float hue = (team.hashCode() & 0xFFFF) / 65536.0f;
        return Mth.hsvToRgb(hue, 0.75f, 0.95f) & 0xFFFFFF;
    }

    /**
     * The game's teams with their players, as the app is told them with each heartbeat (AppLink):
     * a list of team (the number), id, name, colour (as the setup names it), hive and players (id, name).
     */
    public static JsonArray roster(MinecraftServer server) {
        TeamRoster roster = TeamRoster.get(server);
        JsonArray list = new JsonArray();
        for (Team team : teams) {
            JsonObject entry = new JsonObject();
            entry.addProperty("team", team.number());
            entry.addProperty("id", team.id().toString());
            entry.addProperty("name", team.name());
            entry.addProperty("colour", team.colourName());
            entry.addProperty("hive", team.hive());
            JsonArray players = new JsonArray();
            for (TeamRoster.Member member : roster.members(team.number())) {
                JsonObject player = new JsonObject();
                player.addProperty("id", member.id().toString());
                player.addProperty("name", member.name());
                players.add(player);
            }
            entry.add("players", players);
            list.add(entry);
        }
        return list;
    }

    // ---------------------------------------------------------------- who goes where

    /** How many places a team still keeps: the players it is kept for who are on no team and not watching. */
    private static int kept(Team team, TeamRoster roster) {
        int kept = 0;
        for (String name : team.reserved()) {
            if (!roster.knows(name)) kept++;
        }
        return kept;
    }

    /**
     * Whether a team can take this player: it is the team of the defeated, or a place on it is kept for
     * them, or they are on it already, or it has room. It has room with fewer players than a team may
     * have, counting the places it still keeps, while the game has fewer than it may have (a player who
     * only changes teams adds none).
     */
    public static boolean room(TeamRoster roster, Team team, UUID player, String name) {
        if (team.number() == DEFEATED || team.reserved().contains(name.toLowerCase(Locale.ROOT))) return true;
        int now = roster.teamOf(player);
        if (now == team.number()) return true;
        if (roster.members(team.number()).size() + kept(team, roster) >= rules.maxPerTeam()) return false;
        if (now > DEFEATED) return true; // already one of the game's players
        int playing = 0;
        for (Team other : teams) {
            if (other.number() != DEFEATED) playing += roster.members(other.number()).size() + kept(other, roster);
        }
        return playing < rules.maxPlayers();
    }

    /** Whether the game can take one more spectator. */
    private static boolean roomToWatch(TeamRoster roster) {
        return roster.members(TeamRoster.SPECTATOR).size() < rules.maxSpectators();
    }

    /** The teams a player with no team could go to, in the order of their numbers. */
    private static List<Team> open(TeamRoster roster, UUID player, String name) {
        List<Team> open = new ArrayList<>();
        for (Team team : teams) {
            if (team.number() != DEFEATED && room(roster, team, player, name)) open.add(team);
        }
        return open;
    }

    /**
     * Where a player on no team goes, as the top of this file has it: the number of a team,
     * {@link TeamRoster#SPECTATOR}, or {@link TeamRoster#NONE} for one who has to wait (to pick, for the
     * host, or for room).
     */
    public static int placeFor(TeamRoster roster, UUID player, String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Team team : teams) {
            if (team.reserved().contains(lower)) return team.number();
        }
        List<Team> open = open(roster, player, name);
        if (open.isEmpty()) return roomToWatch(roster) ? TeamRoster.SPECTATOR : TeamRoster.NONE;
        return switch (rules.newPlayers()) {
            case "choose", "host" -> TeamRoster.NONE;
            case "random" -> open.get(ThreadLocalRandom.current().nextInt(open.size())).number();
            default -> { // "smallest": the fewest players, and of those the lowest number
                Team smallest = open.get(0);
                for (Team team : open) {
                    if (roster.members(team.number()).size() < roster.members(smallest.number()).size()) smallest = team;
                }
                yield smallest.number();
            }
        };
    }

    /** Whether this player has neither a team nor a spectator's place, in a world where everyone has one. */
    public static boolean unplaced(Player player) {
        MinecraftServer server = player.getServer();
        return server != null && !teams.isEmpty() && TeamRoster.get(server).teamOf(player.getUUID()) == TeamRoster.NONE;
    }

    /** What a player held for want of a team reads above the hotbar. */
    static Component waiting(ServerPlayer player) {
        TeamRoster roster = TeamRoster.get(player.server);
        List<Team> open = open(roster, player.getUUID(), player.getGameProfile().getName());
        if (open.isEmpty()) return Component.translatable("hivecraft.team.wait.full");
        if (!rules.newPlayers().equals("choose")) return Component.translatable("hivecraft.team.wait.host");
        String list = open.stream().map(team -> team.number() + " " + team.name()).collect(Collectors.joining(", "));
        return Component.translatable("hivecraft.team.wait.choose", list);
    }

    /**
     * Puts a player on a team, or among the spectators, and says so to everyone. A player who is online
     * is given the mode that goes with it: the spectator's, or the world's own for one who was watching.
     */
    private static void assign(MinecraftServer server, UUID id, String name, int number) {
        TeamRoster roster = TeamRoster.get(server);
        int before = roster.teamOf(id);
        if (before == number) return;
        roster.put(id, name, number);
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (number == TeamRoster.SPECTATOR) {
            if (player != null) player.setGameMode(GameType.SPECTATOR);
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.watching", name), false);
        } else {
            if (player != null && before == TeamRoster.SPECTATOR && player.isSpectator()) player.setGameMode(playing(server));
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.joined", name, named(byNumber(number))), false);
        }
    }

    /** The mode a player plays in: the world's own, which a set up world has as survival. */
    private static GameType playing(MinecraftServer server) {
        GameType mode = server.getDefaultGameType();
        return mode == GameType.SPECTATOR ? GameType.SURVIVAL : mode;
    }

    /** Places a player who is on no team and not watching, where there is somewhere for them to go. */
    private static void place(ServerPlayer player) {
        if (player.isSpectator()) return; // put there by hand: left alone while they stay
        String name = player.getGameProfile().getName();
        int number = placeFor(TeamRoster.get(player.server), player.getUUID(), name);
        if (number != TeamRoster.NONE) assign(player.server, player.getUUID(), name, number);
    }

    /** A player who comes online is placed at once, and a member under a new name is kept under it. */
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        TeamRoster roster = TeamRoster.get(player.server);
        roster.seen(player.getUUID(), player.getGameProfile().getName());
        if (unplaced(player)) place(player);
    }

    /** Every second: whoever is on no team is placed if they can be now, and a spectator is kept one. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (teams.isEmpty() || server.getTickCount() % LOOK_EVERY != 0) return;
        TeamRoster roster = TeamRoster.get(server);
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            int team = roster.teamOf(player.getUUID());
            if (team == TeamRoster.NONE) place(player);
            else if (team == TeamRoster.SPECTATOR && !player.isSpectator()) player.setGameMode(GameType.SPECTATOR);
        }
    }

    // ---------------------------------------------------------------- the commands

    /** The commands for the teams: a player's to pick one, and the host's. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("join")
                        .requires(CommandSourceStack::isPlayer)
                        .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(Teams::join)))
                .then(Commands.literal("team")
                        .requires(WorldStart::host)
                        .executes(context -> list(context.getSource()))
                        .then(Commands.literal("set")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                        .then(Commands.argument("team", IntegerArgumentType.integer(0)).executes(Teams::set))))
                        .then(Commands.literal("spectate")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile()).executes(Teams::spectate)))));
    }

    private static int list(CommandSourceStack source) {
        if (teams.isEmpty()) {
            source.sendFailure(Component.translatable("hivecraft.team.none"));
            return 0;
        }
        TeamRoster roster = TeamRoster.get(source.getServer());
        for (Team team : teams) {
            Component who = names(roster, team.number());
            source.sendSuccess(() -> Component.translatable("hivecraft.team.line", team.number(), named(team), who), false);
        }
        if (rules.maxSpectators() > 0) {
            Component who = names(roster, TeamRoster.SPECTATOR);
            source.sendSuccess(() -> Component.translatable("hivecraft.team.spectators", who), false);
        }
        return teams.size();
    }

    private static Component names(TeamRoster roster, int team) {
        String players = roster.members(team).stream().map(TeamRoster.Member::name).collect(Collectors.joining(", "));
        return players.isEmpty() ? Component.translatable("hivecraft.team.nobody") : Component.literal(players);
    }

    private static int join(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        TeamRoster roster = TeamRoster.get(source.getServer());
        String name = player.getGameProfile().getName();
        int number = IntegerArgumentType.getInteger(context, "team");
        Team team = byNumber(number);
        Team now = byNumber(roster.teamOf(player.getUUID()));
        Component refusal = teams.isEmpty() ? Component.translatable("hivecraft.team.none")
                : now != null ? Component.translatable("hivecraft.team.join.already", named(now))
                : !rules.newPlayers().equals("choose") ? Component.translatable("hivecraft.team.join.not_yours")
                : team == null ? Component.translatable("hivecraft.team.unknown", number)
                : !room(roster, team, player.getUUID(), name) ? Component.translatable("hivecraft.team.full", named(team))
                : null;
        if (refusal != null) {
            source.sendFailure(refusal);
            return 0;
        }
        assign(source.getServer(), player.getUUID(), name, number);
        return 1;
    }

    private static int set(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        int number = IntegerArgumentType.getInteger(context, "team");
        Team team = byNumber(number);
        if (team == null) {
            source.sendFailure(Component.translatable(teams.isEmpty() ? "hivecraft.team.none" : "hivecraft.team.unknown", number));
            return 0;
        }
        TeamRoster roster = TeamRoster.get(source.getServer());
        int set = 0;
        for (GameProfile player : GameProfileArgument.getGameProfiles(context, "players")) {
            if (room(roster, team, player.getId(), player.getName())) {
                assign(source.getServer(), player.getId(), player.getName(), number);
                source.sendSuccess(() -> Component.translatable("hivecraft.team.set", player.getName(), named(team)), true);
                set++;
            } else {
                source.sendFailure(Component.translatable("hivecraft.team.full", named(team)));
            }
        }
        return set;
    }

    private static int spectate(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (teams.isEmpty()) {
            source.sendFailure(Component.translatable("hivecraft.team.none"));
            return 0;
        }
        TeamRoster roster = TeamRoster.get(source.getServer());
        Collection<GameProfile> players = GameProfileArgument.getGameProfiles(context, "players");
        int set = 0;
        for (GameProfile player : players) {
            if (roster.teamOf(player.getId()) == TeamRoster.SPECTATOR) continue;
            if (!roomToWatch(roster)) {
                source.sendFailure(Component.translatable("hivecraft.team.no_spectators"));
                break;
            }
            assign(source.getServer(), player.getId(), player.getName(), TeamRoster.SPECTATOR);
            source.sendSuccess(() -> Component.translatable("hivecraft.team.set_watching", player.getName()), true);
            set++;
        }
        return set;
    }

    /** A team's name in its colour. */
    private static Component named(Team team) {
        return Component.literal(team.name()).withColor(team.colour());
    }

    // ---------------------------------------------------------------- FTB Teams

    /** The FTB Teams team with this id, or null. */
    private static Object team(UUID id) throws ReflectiveOperationException {
        Object manager = manager();
        if (manager == null) return null;
        Method find = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamByID", UUID.class);
        return ((Optional<?>) find.invoke(manager, id)).orElse(null);
    }

    /** FTB Teams' manager, or null while it has none (no world is running). Throws without FTB Teams. */
    private static Object manager() throws ReflectiveOperationException {
        Object api = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null);
        Class<?> apiType = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API");
        if (!(Boolean) apiType.getMethod("isManagerLoaded").invoke(api)) return null;
        return apiType.getMethod("getManager").invoke(api);
    }
}

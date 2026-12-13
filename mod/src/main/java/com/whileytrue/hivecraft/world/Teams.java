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
import java.util.function.Consumer;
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
 *                   leader, goes to that team, however full it is. A place the host adds to the setup of
 *                   a world that is already running is given when the world restarts with that setup
 *                   (since mod 2.52.0): a player who is on another team by then, or watching, is moved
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
 *   /hivecraft switch <team>                    a player moves to another team, where the setup has switching on
 *   /hivecraft team leader <team> <player>      the host: names the one of a team's players who leads it ({@link #leader})
 *   /hivecraft team defeat <team>               the host: puts a team out of the game ({@link #defeat})
 *   /hivecraft team restore <team>              the host: lets it back in; its players stay where they went
 *
 * The host is held to the same limits. There is no taking a player off every team: they go to another, or
 * become a spectator.
 *
 * A team that is out of the game takes no player, new, switching or put there by the host. Its own went
 * where the setup sends the defeated when it fell.
 *
 * All of this can be asked for in the app too, which hands the game orders (AppOrders).
 *
 * Which teams are allied is TeamAlliances'.
 *
 * Two things follow the teams and never lead them: the game's own scoreboard teams (TeamBoard: name
 * colours, and no hurting a team mate where the setup has friendly fire off) and, with FTB Teams
 * installed, its parties (compat/FtbParties: FTB Chunks' claims are a party's).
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
     * @param leader     the player the setup names as its leader, in lower case; "" where it names none
     */
    public record Team(int number, UUID id, String name, String colourName, int colour, boolean hive, Set<String> reserved, String leader) {
    }

    /**
     * What the setup says of joining.
     *
     * @param maxPlayers    the most players on all the teams together
     * @param maxPerTeam    the most players on one team
     * @param newPlayers    where a new player goes: "smallest", "random", "choose" or "host"
     * @param maxSpectators the most spectators; 0 = none are allowed
     * @param friendlyFire  whether team mates can hurt each other
     * @param switching     whether players may move themselves to another team: "off", "host" (only the
     *                      host moves them), "losing" (to a losing team only) or "on"
     * @param defeatedJoin  where a defeated team's players go: "defeated_team", or to a team still
     *                      playing by "smallest", "losing", "random", "choose" or "host"
     * @param defeatedWatch whether the players of the team of the defeated only watch
     */
    private record Rules(int maxPlayers, int maxPerTeam, String newPlayers, int maxSpectators, boolean friendlyFire,
                         String switching, String defeatedJoin, boolean defeatedWatch) {
    }

    private static final Rules NO_RULES = new Rules(Integer.MAX_VALUE, Integer.MAX_VALUE, "smallest", 0, true, "off", "defeated_team", true);
    /** What keeps another mod's teams in step with these (compat/FtbParties); nothing without such a mod. */
    private static volatile Consumer<MinecraftServer> mirror = server -> { };
    private static volatile List<Team> teams = List.of(); // read by the game's own thread and a client's
    private static volatile Rules rules = NO_RULES;

    private Teams() {
    }

    private static java.util.Map<String, Integer> newPlaces = java.util.Map.of(); // places a changed setup keeps anew, until the teams are loaded

    public static void started(MinecraftServer server) {
        String setup = HiveWorldData.get(server).setup();
        teams = List.copyOf(renamed(TeamRoster.get(server), read(setup)));
        rules = teams.isEmpty() ? NO_RULES : rules(setup);
        place(server);
        TeamAlliances.started(server);
        TeamBoard.sync(server, teams, rules.friendlyFire()); // with no teams, clears away an earlier game's
    }

    /**
     * The places a setup keeps that the one before it did not: each player's name in lower case, and the
     * number of the team that now keeps a place for them (a team's named leader has one too). A place a
     * player had kept already is not among them, so a player the host has since moved elsewhere is not
     * fetched back by a setup that changed something else.
     */
    public static java.util.Map<String, Integer> newlyKept(String before, String after) {
        java.util.Map<Integer, Set<String>> had = new java.util.HashMap<>();
        for (Team team : read(before)) had.put(team.number(), team.reserved());
        java.util.Map<String, Integer> kept = new java.util.LinkedHashMap<>();
        for (Team team : read(after)) {
            if (team.number() == DEFEATED) continue;
            for (String name : team.reserved()) {
                if (!had.getOrDefault(team.number(), Set.of()).contains(name)) kept.put(name, team.number());
            }
        }
        return kept;
    }

    /** The places the setup this world has just taken keeps anew (SetupSync), to be given when the teams are loaded. */
    static void keep(java.util.Map<String, Integer> places) {
        newPlaces = java.util.Map.copyOf(places);
    }

    /**
     * Gives the places a changed setup keeps anew to the players who are in the game already: one who is
     * on another team, or watching, goes to the team that now keeps a place for them, as the host's own
     * move would put them. One the game has never seen has theirs when they first join (placeFor). A team
     * that is out of the game takes nobody.
     */
    private static void place(MinecraftServer server) {
        java.util.Map<String, Integer> places = newPlaces;
        newPlaces = java.util.Map.of();
        TeamRoster roster = TeamRoster.get(server);
        places.forEach((name, number) -> {
            TeamRoster.Member member = roster.named(name);
            if (member == null || member.team() == number || byNumber(number) == null || roster.isDefeated(number)) return;
            assign(server, member.id(), member.name(), number);
            LOGGER.info("HiveCraft: the changed setup keeps a place for {} on team {}, so they were moved to it", member.name(), number);
        });
    }

    /** The setup's teams under the names they were given in the game since, where they were given any (rename). */
    private static List<Team> renamed(TeamRoster roster, List<Team> read) {
        List<Team> named = new ArrayList<>();
        for (Team team : read) {
            String given = roster.renamed(team.number(), team.name());
            named.add(given == null ? team : new Team(team.number(), team.id(), given, team.colourName(), team.colour(), team.hive(), team.reserved(), team.leader()));
        }
        return named;
    }

    /** Whether two scoreboard teams, by their names there, are one of the game's own teams (TeamBoard), and the same one:
     *  what a player's map goes by to show them their team mates and nobody else (client/TeamRadar). No team is no match. */
    public static boolean sameBoardTeam(String viewer, String other) {
        return viewer != null && viewer.startsWith(TeamBoard.PREFIX) && viewer.equals(other);
    }

    /** The name of a team's own scoreboard team (TeamBoard), which a client knows its player's by. */
    public static String boardName(int number) {
        return TeamBoard.PREFIX + number;
    }

    /** Whether a scoreboard team, by its name there, is one of the game's own teams and another than this one. */
    public static boolean otherBoardTeam(String viewer, String other) {
        return viewer != null && viewer.startsWith(TeamBoard.PREFIX) && !viewer.equals(other);
    }

    /** The longest a team's name may be. */
    public static final int NAME_LENGTH = 40;

    /**
     * Why a team cannot be given this name: a translation key, or null where it can. The name is taken as
     * it comes, trimmed by whoever asks. No team but one of the setup's own (1 to 5) is renamed, and no two
     * teams have one name, however it is typed.
     */
    public static String renameRefusal(int number, String name) {
        if (byNumber(number) == null || number == DEFEATED) return "hivecraft.team.unknown";
        if (name.isEmpty() || name.length() > NAME_LENGTH || name.chars().anyMatch(Character::isISOControl)) return "hivecraft.team.rename.bad";
        for (Team other : teams) {
            if (other.number() != number && other.name().equalsIgnoreCase(name)) return "hivecraft.team.rename.taken";
        }
        return null;
    }

    /**
     * Gives a team another name, from the app (AppOrders: "rename"). It is the team's from then on wherever
     * the game says it: the scoreboard's team, its FTB Teams party, its team chests' label, what the app is
     * told with every heartbeat. Kept in the world (TeamRoster) with the name the setup had, so a restart
     * does not bring the setup's back; a setup that names the team anew is followed again.
     *
     * @return false where renameRefusal says why not
     */
    public static boolean rename(MinecraftServer server, int number, String name) {
        if (renameRefusal(number, name) != null) return false;
        Team was = byNumber(number);
        if (was.name().equals(name)) return true;
        String setupName = was.name();
        for (Team team : read(HiveWorldData.get(server).setup())) {
            if (team.number() == number) setupName = team.name();
        }
        TeamRoster.get(server).rename(number, setupName, name);
        List<Team> now = new ArrayList<>();
        for (Team team : teams) {
            now.add(team.number() != number ? team : new Team(team.number(), team.id(), name, team.colourName(), team.colour(), team.hive(), team.reserved(), team.leader()));
        }
        teams = List.copyOf(now);
        follow(server);
        return true;
    }

    /** Has this run every second, and whenever a player changes teams, in a world with teams. */
    public static void mirror(Consumer<MinecraftServer> keeper) {
        mirror = keeper;
    }

    /** Brings what follows the teams in step with them: the scoreboard's teams (TeamBoard) and another mod's. */
    public static void follow(MinecraftServer server) {
        TeamBoard.sync(server, teams, rules.friendlyFire());
        mirror.accept(server);
    }

    public static void stopped() {
        teams = List.of();
        rules = NO_RULES;
        newPlaces = java.util.Map.of();
        TeamAlliances.stopped();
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
        String named = "";
        if (number != DEFEATED) {
            if (from.has("reserved_for") && from.get("reserved_for").isJsonArray()) {
                from.getAsJsonArray("reserved_for").forEach(player -> reserved.add(player.getAsString().trim().toLowerCase(Locale.ROOT)));
            }
            String leader = from.has("leader") ? from.get("leader").getAsString().trim().toLowerCase(Locale.ROOT) : "";
            if (!leader.equals("random")) named = leader; // "random" = no leader was named
            reserved.add(named);
            reserved.remove("");
        }
        return new Team(number, id, name.isEmpty() ? unnamed : name, colourName, rgb, hive, Set.copyOf(reserved), named);
    }

    /** What a setup says of joining. A setup that leaves a limit out has none, and its new players go to the smallest team. */
    private static Rules rules(String setup) {
        try {
            JsonObject section = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("teams");
            String newPlayers = section.has("new_players") ? section.get("new_players").getAsString() : NO_RULES.newPlayers();
            boolean spectators = section.has("spectators") && section.get("spectators").getAsBoolean();
            String switching = text(section, "team_switching", "off");
            if (switching.equals("limited")) switching = text(section, "team_switching_limit", "losing_team").equals("host") ? "host" : "losing";
            // a setup with a team of the defeated sends the defeated there; one without names how they are spread
            JsonObject defeated = section.has("defeated_team") && section.get("defeated_team").isJsonObject() ? section.getAsJsonObject("defeated_team") : null;
            String defeatedJoin = defeated != null && !text(section, "defeated_players", "defeated_team").equals("reassign")
                    ? "defeated_team" : text(section, "defeated_players_join", "smallest");
            return new Rules(number(section, "max_players", Integer.MAX_VALUE), number(section, "max_players_per_team", Integer.MAX_VALUE),
                    newPlayers, spectators ? number(section, "max_starting_spectators", 0) : 0,
                    !section.has("friendly_fire") || section.get("friendly_fire").getAsBoolean(),
                    switching, defeatedJoin, defeated == null || !text(defeated, "players", "spectate").equals("play"));
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read how players join in the world's setup, so its teams have no limits", e);
            return NO_RULES;
        }
    }

    private static String text(JsonObject from, String name, String fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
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
     * a list of team (the number), id, name, colour (as the setup names it), hive, leader (the id of the player who leads it, where it has players), alliance (its name,
     * where the team is in one), defeated (true, where it is out of the game), offers (the numbers of the teams
     * that have offered it an alliance) and players (id, name).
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
            TeamRoster.Member leader = leader(roster, team);
            if (leader != null) entry.addProperty("leader", leader.id().toString());
            String alliance = TeamAlliances.get(server).of(team.number());
            if (alliance != null) entry.addProperty("alliance", alliance);
            if (roster.isDefeated(team.number())) entry.addProperty("defeated", true);
            JsonArray offers = new JsonArray();
            TeamAlliances.get(server).offersTo(team.number()).forEach(offers::add);
            entry.add("offers", offers);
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

    // ---------------------------------------------------------------- who leads

    /**
     * The player who leads a team, or null for a team with no players. A team has one leader: the player
     * written down as it while they are on the team; else the one the setup names, if they are on it; else
     * one of its players drawn at random, who leads until they leave it. The player the setup names takes
     * over when they are put on the team ({@link #assign}), and the host can name another
     * (/hivecraft team leader). A leader speaks for the team: only they make and leave its alliances.
     */
    public static TeamRoster.Member leader(TeamRoster roster, Team team) {
        List<TeamRoster.Member> members = roster.members(team.number());
        if (members.isEmpty()) return null;
        UUID kept = roster.leader(team.number());
        TeamRoster.Member leads = null;
        for (TeamRoster.Member member : members) {
            if (member.id().equals(kept)) return member;
            if (!team.leader().isEmpty() && member.name().equalsIgnoreCase(team.leader())) leads = member;
        }
        if (leads == null) leads = members.get(ThreadLocalRandom.current().nextInt(members.size()));
        roster.setLeader(team.number(), leads.id());
        return leads;
    }

    // ---------------------------------------------------------------- who goes where

    /** How many places a team still keeps: the players it is kept for who are on no team and not watching. */
    private static int kept(Team team, TeamRoster roster) {
        int kept = 0;
        if (roster.isDefeated(team.number())) return 0;
        for (String name : team.reserved()) {
            if (!roster.knows(name)) kept++;
        }
        return kept;
    }

    /**
     * Whether a team can take this player: never a team that is out of the game; else it is the team of the defeated, or a place on it is kept for
     * them, or they are on it already, or it has room. It has room with fewer players than a team may
     * have, counting the places it still keeps, while the game has fewer than it may have (a player who
     * only changes teams adds none).
     */
    public static boolean room(TeamRoster roster, Team team, UUID player, String name) {
        if (roster.isDefeated(team.number())) return false; // a team that is out of the game takes nobody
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
    static boolean roomToWatch(TeamRoster roster) {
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
        // a player whose team was defeated goes by the rule for the defeated, and has no place kept
        String defeatedRule = roster.awaiting(player);
        String lower = name.toLowerCase(Locale.ROOT);
        for (Team team : teams) {
            if (defeatedRule == null && team.reserved().contains(lower) && !roster.isDefeated(team.number())) return team.number();
        }
        return placeBy(roster, player, name, defeatedRule != null ? defeatedRule : rules.newPlayers());
    }

    /** Where a player goes by a rule ("smallest", "losing", "random", "choose" or "host"), places kept aside. */
    private static int placeBy(TeamRoster roster, UUID player, String name, String rule) {
        List<Team> open = open(roster, player, name);
        if (open.isEmpty()) return roomToWatch(roster) ? TeamRoster.SPECTATOR : TeamRoster.NONE;
        return switch (rule) {
            case "choose", "host" -> TeamRoster.NONE;
            case "random" -> open.get(ThreadLocalRandom.current().nextInt(open.size())).number();
            default -> { // "smallest": the fewest players, and of those the lowest number. "losing" too, until there is a score to lose by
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

    /** Whether a player on no team picks their own: the rule for new players says so, or the rule for the defeated did when their team fell. */
    public static boolean mayPick(TeamRoster roster, UUID player) {
        String defeatedRule = roster.awaiting(player);
        return (defeatedRule != null ? defeatedRule : rules.newPlayers()).equals("choose");
    }

    /** What a player held for want of a team reads above the hotbar. */
    static Component waiting(ServerPlayer player) {
        TeamRoster roster = TeamRoster.get(player.server);
        List<Team> open = open(roster, player.getUUID(), player.getGameProfile().getName());
        if (open.isEmpty()) return Component.translatable("hivecraft.team.wait.full");
        if (!mayPick(roster, player.getUUID())) return Component.translatable("hivecraft.team.wait.host");
        String list = open.stream().map(team -> team.number() + " " + team.name()).collect(Collectors.joining(", "));
        return Component.translatable("hivecraft.team.wait.choose", list);
    }

    /**
     * Puts a player on a team, or among the spectators, and says so to everyone. A player who is online
     * is given the mode that goes with it: the spectator's, or the world's own for one who was watching.
     */
    static void assign(MinecraftServer server, UUID id, String name, int number) {
        TeamRoster roster = TeamRoster.get(server);
        int before = roster.teamOf(id);
        if (before == number) return;
        roster.put(id, name, number);
        Team joined = byNumber(number);
        if (joined != null && !joined.leader().isEmpty() && name.equalsIgnoreCase(joined.leader())) roster.setLeader(number, id); // the leader the setup names
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (number == TeamRoster.SPECTATOR) {
            if (player != null) player.setGameMode(GameType.SPECTATOR);
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.watching", name), false);
        } else {
            boolean watched = before == TeamRoster.SPECTATOR || before == DEFEATED && rules.defeatedWatch();
            if (player != null && watches(number)) player.setGameMode(GameType.SPECTATOR);
            else if (player != null && watched && player.isSpectator()) player.setGameMode(playing(server));
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.joined", name, named(byNumber(number))), false);
        }
        follow(server);
    }

    /** Whether the players of this team only watch: the spectators, and the team of the defeated where the setup has them watch. */
    private static boolean watches(int team) {
        return team == TeamRoster.SPECTATOR || team == DEFEATED && rules.defeatedWatch();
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
        // a player who ticked, in the app, that they will join as a spectator watches, where there is room to
        boolean watches = WorldStart.wantsToWatch(name) && roomToWatch(TeamRoster.get(player.server));
        int number = watches ? TeamRoster.SPECTATOR : placeFor(TeamRoster.get(player.server), player.getUUID(), name);
        if (number != TeamRoster.NONE) assign(player.server, player.getUUID(), name, number);
    }

    /** A player who comes online is placed at once, and a member under a new name is kept under it. */
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        TeamRoster roster = TeamRoster.get(player.server);
        roster.seen(player.getUUID(), player.getGameProfile().getName());
        if (unplaced(player)) place(player);
    }

    /** Every second: whoever is on no team is placed if they can be now, a spectator is kept one, and what
     *  follows the teams (the scoreboard, FTB Teams) is put back in step, whatever was changed there. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (teams.isEmpty() || server.getTickCount() % LOOK_EVERY != 0) return;
        TeamRoster roster = TeamRoster.get(server);
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            int team = roster.teamOf(player.getUUID());
            if (team == TeamRoster.NONE) place(player);
            else if (watches(team) && !player.isSpectator()) player.setGameMode(GameType.SPECTATOR);
        }
        follow(server);
    }

    // ---------------------------------------------------------------- the commands

    /** The commands for the teams: a player's to pick one, and the host's. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("join")
                        .requires(CommandSourceStack::isPlayer)
                        .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(Teams::join)))
                .then(Commands.literal("switch")
                        .requires(CommandSourceStack::isPlayer)
                        .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(Teams::switching)))
                .then(Commands.literal("team")
                        .requires(WorldStart::host)
                        .executes(context -> list(context.getSource()))
                        .then(Commands.literal("set")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                        .then(Commands.argument("team", IntegerArgumentType.integer(0)).executes(Teams::set))))
                        .then(Commands.literal("spectate")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile()).executes(Teams::spectate)))
                        .then(Commands.literal("leader")
                                .then(Commands.argument("team", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("players", GameProfileArgument.gameProfile()).executes(Teams::leading))))
                        .then(Commands.literal("defeat")
                                .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(context -> defeating(context, true))))
                        .then(Commands.literal("restore")
                                .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(context -> defeating(context, false))))));
    }

    private static int list(CommandSourceStack source) {
        if (teams.isEmpty()) {
            source.sendFailure(Component.translatable("hivecraft.team.none"));
            return 0;
        }
        TeamRoster roster = TeamRoster.get(source.getServer());
        for (Team team : teams) {
            TeamRoster.Member leader = leader(roster, team);
            String players = roster.members(team.number()).stream()
                    .map(member -> member == leader ? member.name() + " (leader)" : member.name()).collect(Collectors.joining(", "));
            Component who = players.isEmpty() ? Component.translatable("hivecraft.team.nobody") : Component.literal(players);
            String line = roster.isDefeated(team.number()) ? "hivecraft.team.line_defeated" : "hivecraft.team.line";
            source.sendSuccess(() -> Component.translatable(line, team.number(), named(team), who), false);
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
                : !mayPick(roster, player.getUUID()) ? Component.translatable("hivecraft.team.join.not_yours")
                : team == null ? Component.translatable("hivecraft.team.unknown", number)
                : roster.isDefeated(number) ? Component.translatable("hivecraft.team.is_defeated", named(team))
                : !room(roster, team, player.getUUID(), name) ? Component.translatable("hivecraft.team.full", named(team))
                : null;
        if (refusal != null) {
            source.sendFailure(refusal);
            return 0;
        }
        assign(source.getServer(), player.getUUID(), name, number);
        return 1;
    }

    /**
     * Why a player may not move themselves to a team, as the line they are told; null = they may. They
     * may where the setup has switching on, to a team still playing that has room. Where it is limited to
     * a losing team nobody may yet: there is no score to lose by.
     */
    public static String switchRefusal(TeamRoster roster, UUID player, String name, int to) {
        if (teams.isEmpty()) return "hivecraft.team.none";
        int now = roster.teamOf(player);
        if (now <= DEFEATED) return "hivecraft.switch.no_team"; // nor from the team of the defeated
        if (!rules.switching().equals("on")) return "hivecraft.switch." + rules.switching();
        Team team = byNumber(to);
        if (team == null || to == DEFEATED) return "hivecraft.team.unknown";
        if (now == to) return "hivecraft.switch.same";
        if (roster.isDefeated(to)) return "hivecraft.team.is_defeated";
        return room(roster, team, player, name) ? null : "hivecraft.team.full";
    }

    private static int switching(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String name = player.getGameProfile().getName();
        int number = IntegerArgumentType.getInteger(context, "team");
        String refusal = switchRefusal(TeamRoster.get(source.getServer()), player.getUUID(), name, number);
        if (refusal != null) {
            Team team = byNumber(number);
            source.sendFailure(Component.translatable(refusal, team == null || refusal.endsWith(".unknown") ? number : named(team)));
            return 0;
        }
        assign(source.getServer(), player.getUUID(), name, number);
        return 1;
    }

    /**
     * Puts a team out of the game. Its players go where the setup sends the defeated: to the team of the
     * defeated, to watch or to play on as the setup has it; or to a team still playing, by the rule the
     * setup names (one who is to pick, or to be picked for by the host, is on no team until then, and
     * held). The team leaves its alliance, takes no more players, and is told to the app as defeated.
     * False when there is no such team, or it is out already. The host's command calls this, and a hive
     * broken by an enemy in a deathmatch (hive/HiveLands); a regent killed and no hive in time are not built.
     * For now (the host, 2026-12-13) a defeat holds the game: frozen until the host resumes it, with
     * /hivecraft resume or by freezing and unfreezing it in the app. Restoring the team lets it go on too.
     */
    public static boolean defeat(MinecraftServer server, int number) {
        TeamRoster roster = TeamRoster.get(server);
        Team team = byNumber(number);
        if (team == null || number == DEFEATED || !roster.setDefeated(number, true)) return false;
        TeamAlliances.get(server).put(number, null);
        HiveWorldData.get(server).setHeldForDefeat(true); // for now the game stops there, until the host resumes it (WorldStart)
        server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.defeated", named(team)), false);
        for (TeamRoster.Member member : roster.members(number)) {
            String rule = rules.defeatedJoin();
            int to = rule.equals("defeated_team") ? DEFEATED : placeBy(roster, member.id(), member.name(), rule);
            if (to == TeamRoster.NONE) roster.await(member.id(), rule.equals("choose") ? "choose" : "host"); // with no room anywhere, the host's to place
            else assign(server, member.id(), member.name(), to);
        }
        follow(server);
        return true;
    }

    private static int leading(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        int number = IntegerArgumentType.getInteger(context, "team");
        Team team = byNumber(number);
        if (team == null) {
            source.sendFailure(Component.translatable(teams.isEmpty() ? "hivecraft.team.none" : "hivecraft.team.unknown", number));
            return 0;
        }
        TeamRoster roster = TeamRoster.get(source.getServer());
        Collection<GameProfile> players = GameProfileArgument.getGameProfiles(context, "players");
        GameProfile player = players.iterator().next();
        if (players.size() != 1 || roster.teamOf(player.getId()) != number) {
            source.sendFailure(Component.translatable("hivecraft.team.leader.not_member", named(team)));
            return 0;
        }
        lead(source.getServer(), team, player.getId(), player.getName());
        return 1;
    }

    /** Names one of a team's players its leader, and says so to everyone. */
    static void lead(MinecraftServer server, Team team, UUID player, String name) {
        TeamRoster.get(server).setLeader(team.number(), player);
        server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.leader.set", name, named(team)), false);
    }

    /** Lets a defeated team back into the game, and says so to everyone. False when it is not out of it. */
    public static boolean restore(MinecraftServer server, int number) {
        Team team = byNumber(number);
        if (team == null || !TeamRoster.get(server).setDefeated(number, false)) return false;
        HiveWorldData.get(server).setHeldForDefeat(false);
        server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.team.restored", named(team)), false);
        follow(server);
        return true;
    }

    private static int defeating(CommandContext<CommandSourceStack> context, boolean out) {
        CommandSourceStack source = context.getSource();
        int number = IntegerArgumentType.getInteger(context, "team");
        Team team = byNumber(number);
        if (team == null) {
            source.sendFailure(Component.translatable(teams.isEmpty() ? "hivecraft.team.none" : "hivecraft.team.unknown", number));
            return 0;
        }
        if (out ? !defeat(source.getServer(), number) : !restore(source.getServer(), number)) {
            source.sendFailure(Component.translatable(out ? "hivecraft.team.is_defeated" : "hivecraft.team.not_defeated", named(team)));
            return 0;
        }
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
            if (roster.isDefeated(number)) {
                source.sendFailure(Component.translatable("hivecraft.team.is_defeated", named(team)));
            } else if (room(roster, team, player.getId(), player.getName())) {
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
    static Component named(Team team) {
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

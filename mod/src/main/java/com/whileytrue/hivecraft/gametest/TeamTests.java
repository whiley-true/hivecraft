package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonArray;
import com.whileytrue.hivecraft.chest.TeamChest;
import com.whileytrue.hivecraft.chest.TeamChestBlockEntity;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the game's own teams (world/Teams, world/TeamRoster): {@code gradlew runGameTestServer}
 * in mod/. The test world has no setup, so the test gives it one with two teams and a team of the
 * defeated, and takes it away again. Not covered: the commands, which take players by name (a mock
 * player has none the server can look up), and what happens to a player who is online, who a mock player
 * is not: being placed on coming online, being held while on no team, and a spectator's game mode.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class TeamTests {
    private static final String SETUP = """
            {"teams": {"teams": [
                {"team": 1, "name": "Reds", "colour": "red", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "hive": false}],
              "defeated_team": {"name": "Fallen", "colour": "black", "hive": false}}}""";
    private static final int RED = 0xFF5555;
    private static final BlockPos CHEST = new BlockPos(2, 2, 2);

    /** The setup's teams are the game's, each with an id of its own from the start, and a player is on the team the roster has them on. */
    @GameTest(template = "empty", batch = "teams")
    public static void aPlayerIsOnTheTeamTheRosterHasThemOn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        String before = data.setup();
        Player first = helper.makeMockPlayer(GameType.SURVIVAL);
        Player second = helper.makeMockPlayer(GameType.SURVIVAL);
        Player rival = helper.makeMockPlayer(GameType.SURVIVAL);
        Player loose = helper.makeMockPlayer(GameType.SURVIVAL);
        List<Player> players = List.of(first, second, rival, loose);
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            helper.assertTrue(Teams.all().size() == 3, "two teams and the team of the defeated");
            Teams.Team reds = Teams.byNumber(1);
            helper.assertTrue(reds != null && reds.name().equals("Reds") && reds.colour() == RED && reds.hive(), "a team is as the setup has it");
            helper.assertTrue(reds.id().equals(Teams.id(1)) && Teams.byId(reds.id()) == reds, "with an id made from its number, before it has a player");
            helper.assertTrue(Teams.byNumber(Teams.DEFEATED).name().equals("Fallen") && Teams.byNumber(3) == null, "the defeated are team 0, and there is no third");
            helper.assertTrue(Teams.of(first).equals(first.getUUID()), "a player on no team is a team of their own");

            roster.put(first.getUUID(), "First", 1);
            roster.put(second.getUUID(), "Second", 1);
            roster.put(rival.getUUID(), "Rival", 2);
            helper.assertTrue(Teams.of(first).equals(reds.id()) && Teams.of(second).equals(reds.id()), "two players put on a team are on it");
            helper.assertTrue(Teams.of(rival).equals(Teams.id(2)) && Teams.of(loose).equals(loose.getUUID()), "another is on another, and one is left on none");
            helper.assertTrue(Teams.name(server, Teams.of(first)).equals("Reds") && Teams.colour(Teams.of(first)) == RED, "the team has the setup's name and colour");

            ItemStack chests = new ItemStack(TeamChest.ITEM.get());
            first.setItemInHand(InteractionHand.MAIN_HAND, chests);
            helper.placeAt(first, chests, CHEST.below(), Direction.UP);
            TeamChestBlockEntity chest = helper.getBlockEntity(CHEST);
            helper.assertTrue(reds.id().equals(chest.team()) && chest.colour() == RED, "a chest one of them places is the team's, in its colour");
            helper.assertTrue(TeamChest.mayOpen(second, chest) && !TeamChest.mayOpen(rival, chest), "which a team mate opens and a rival does not");

            JsonArray told = Teams.roster(server);
            helper.assertTrue(told.size() == 3, "the app is told every team");
            JsonArray redPlayers = told.get(1).getAsJsonObject().getAsJsonArray("players");
            helper.assertTrue(told.get(1).getAsJsonObject().get("team").getAsInt() == 1 && redPlayers.size() == 2
                    && redPlayers.get(0).getAsJsonObject().get("name").getAsString().equals("First"), "with its players, by name");
            helper.assertTrue(told.get(0).getAsJsonObject().getAsJsonArray("players").isEmpty(), "and a team with none");

            TeamRoster again = TeamRoster.load(roster.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.teamOf(first.getUUID()) == 1 && again.teamOf(rival.getUUID()) == 2
                    && again.teamOf(loose.getUUID()) == TeamRoster.NONE, "the roster comes back from saving as it went in");

            roster.put(first.getUUID(), "First", 2);
            helper.assertTrue(Teams.of(first).equals(Teams.id(2)) && !TeamChest.mayOpen(first, chest), "a player moved to another team has left the first");
            helper.assertTrue(!Teams.unplaced(first) && Teams.unplaced(loose), "a player on a team has a place, and one on none has not");
            roster.put(loose.getUUID(), "Loose", TeamRoster.SPECTATOR);
            helper.assertTrue(!Teams.unplaced(loose) && Teams.of(loose).equals(loose.getUUID()), "nor has a spectator, who is on no team");
            helper.assertTrue(roster.remove(first.getUUID()) && !roster.remove(first.getUUID()), "a player can be taken off the roster, once");
            helper.assertTrue(Teams.of(first).equals(first.getUUID()) && Teams.unplaced(first), "and then has no team and no place");
        } finally {
            players.forEach(player -> roster.remove(player.getUUID()));
            helper.setBlock(CHEST, Blocks.AIR);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** The setup of {@link #SETUP}'s teams with the rules for joining: the Reds keep two places, a team has two players at most. */
    private static String rules(String newPlayers, int maxPlayers, int spectators) {
        return """
                {"teams": {"new_players": "%s", "max_players": %d, "max_players_per_team": 2, "spectators": %s, "max_starting_spectators": %d,
                  "teams": [
                    {"team": 1, "name": "Reds", "colour": "red", "hive": true, "leader": "Boss", "reserved_for": ["Kept"]},
                    {"team": 2, "name": "Blues", "colour": "blue", "hive": true, "leader": "random", "reserved_for": []}],
                  "defeated_team": {"name": "Fallen", "colour": "black", "hive": false}}}""".formatted(newPlayers, maxPlayers, spectators > 0, spectators);
    }

    private static int place(TeamRoster roster, String name) {
        java.util.UUID id = java.util.UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int team = Teams.placeFor(roster, id, name);
        if (team != TeamRoster.NONE) roster.put(id, name, team);
        return team;
    }

    /** New players go where a place is kept for them, else by the setup's rule, held to its limits, and watch when there is no room. */
    @GameTest(template = "empty", batch = "teams")
    public static void newPlayersGoByTheSetupsRule(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        try {
            data.setSetup(rules("smallest", 4, 1));
            Teams.started(server);
            TeamRoster roster = new TeamRoster();
            Teams.Team reds = Teams.byNumber(1);
            Teams.Team blues = Teams.byNumber(2);
            helper.assertTrue(reds.reserved().equals(java.util.Set.of("kept", "boss")) && blues.reserved().isEmpty(), "a team keeps places for its named leader and its reserved players");
            helper.assertTrue(place(roster, "Ann") == 2, "the Reds' two places are kept, so the first comer goes to the Blues");
            helper.assertTrue(place(roster, "KEPT") == 1, "a kept place is its player's, however the name is typed");
            helper.assertTrue(place(roster, "Bob") == 2, "with one Red place still kept, the next goes to the Blues");
            helper.assertTrue(!Teams.room(roster, blues, java.util.UUID.randomUUID(), "Cat") && !Teams.room(roster, reds, java.util.UUID.randomUUID(), "Cat"), "then neither team has room: one is full, one keeps its last place");
            helper.assertTrue(Teams.room(roster, Teams.byNumber(Teams.DEFEATED), java.util.UUID.randomUUID(), "Cat"), "the team of the defeated always has");
            helper.assertTrue(place(roster, "Cat") == TeamRoster.SPECTATOR, "so the next comer watches");
            helper.assertTrue(place(roster, "Dan") == TeamRoster.NONE, "and with the one spectator's place taken, the one after waits");
            helper.assertTrue(place(roster, "Boss") == 1, "the leader's place was kept all along");

            data.setSetup(rules("smallest", 3, 0));
            Teams.started(server);
            roster = new TeamRoster();
            helper.assertTrue(place(roster, "Ann") == 2, "a game of three with two places kept has room for one more");
            helper.assertTrue(place(roster, "Bob") == TeamRoster.NONE, "and then for nobody, with no spectators allowed");

            data.setSetup(rules("smallest", 8, 0).replace("\"Boss\"", "\"random\"").replace("[\"Kept\"]", "[]"));
            Teams.started(server);
            roster = new TeamRoster();
            helper.assertTrue(place(roster, "Ann") == 1 && place(roster, "Bob") == 2 && place(roster, "Cat") == 1 && place(roster, "Dan") == 2,
                    "with no places kept, new players go to the smallest team, the lowest number first");

            data.setSetup(rules("random", 8, 0));
            Teams.started(server);
            roster = new TeamRoster();
            for (int i = 0; i < 20; i++) helper.assertTrue(place(roster, "Player" + i) == (i < 2 ? 2 : TeamRoster.NONE), "at random, only a team with room is drawn");

            for (String rule : List.of("choose", "host")) {
                data.setSetup(rules(rule, 8, 1));
                Teams.started(server);
                roster = new TeamRoster();
                helper.assertTrue(place(roster, "Ann") == TeamRoster.NONE, rule + ": a new player waits while a team has room");
                helper.assertTrue(place(roster, "Kept") == 1, rule + ": but not one a place is kept for");
                roster.put(java.util.UUID.randomUUID(), "One", 2);
                roster.put(java.util.UUID.randomUUID(), "Two", 2);
                helper.assertTrue(place(roster, "Ann") == TeamRoster.SPECTATOR, rule + ": and watches once none has");
            }
        } finally {
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }
}

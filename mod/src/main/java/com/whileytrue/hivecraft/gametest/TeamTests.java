package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonArray;
import com.whileytrue.hivecraft.chest.TeamChest;
import com.whileytrue.hivecraft.chest.TeamChestBlockEntity;
import com.whileytrue.hivecraft.world.AppOrders;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamAlliances;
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
    public static void aChangedSetupSaysWhichPlacesItKeepsAnew(GameTestHelper helper) {
        String before = """
                {"teams": {"teams": [
                    {"team": 1, "name": "Reds", "colour": "red", "hive": true, "reserved_for": ["Alex"]},
                    {"team": 2, "name": "Blues", "colour": "blue", "hive": true}]}}""";
        String after = """
                {"teams": {"teams": [
                    {"team": 1, "name": "Reds", "colour": "red", "hive": true, "reserved_for": ["Alex", "Blaze"]},
                    {"team": 2, "name": "Blues", "colour": "blue", "hive": true, "reserved_for": ["Casey"], "leader": "Dana"}]}}""";
        java.util.Map<String, Integer> kept = Teams.newlyKept(before, after);
        helper.assertTrue(kept.equals(java.util.Map.of("blaze", 1, "casey", 2, "dana", 2)), "the places added, a named leader's too, and not the one kept before: " + kept);
        helper.assertTrue(Teams.newlyKept(after, after).isEmpty() && Teams.newlyKept(after, before).isEmpty(), "none where nothing was added");
        helper.assertTrue(Teams.newlyKept("", after).size() == 4, "and every one of a world's first setup");
        helper.succeed();
    }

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

            Teams.follow(server);
            net.minecraft.world.scores.Scoreboard board = server.getScoreboard();
            net.minecraft.world.scores.PlayerTeam shown = board.getPlayersTeam("First");
            helper.assertTrue(shown != null && shown.getName().equals("hivecraft_1") && shown == board.getPlayersTeam("Second"), "the scoreboard has the team, with its players");
            helper.assertTrue(shown.getColor() == net.minecraft.ChatFormatting.RED && shown.getDisplayName().getString().equals("Reds"), "in its colour and under its name");
            helper.assertTrue(shown.isAllowFriendlyFire() && board.getPlayerTeam("hivecraft_0") != null, "a setup that says nothing of friendly fire leaves it on; the defeated have a team too");
            board.addPlayerToTeam("Rival", shown);
            Teams.follow(server);
            helper.assertTrue(board.getPlayersTeam("Rival").getName().equals("hivecraft_2"), "a player moved on the scoreboard by hand is put back");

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
            Teams.follow(server);
            helper.assertTrue(board.getPlayersTeam("First").getName().equals("hivecraft_2") && board.getPlayersTeam("Loose") == null, "the scoreboard follows a move, and has no team for a spectator");
            helper.assertTrue(roster.remove(first.getUUID()) && !roster.remove(first.getUUID()), "a player can be taken off the roster, once");
            helper.assertTrue(Teams.of(first).equals(first.getUUID()) && Teams.unplaced(first), "and then has no team and no place");
        } finally {
            players.forEach(player -> roster.remove(player.getUUID()));
            helper.setBlock(CHEST, Blocks.AIR);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.assertTrue(server.getScoreboard().getPlayerTeam("hivecraft_1") == null, "a world with no teams has none on its scoreboard");
        helper.succeed();
    }

    /** A player's name is over their head for their own team alone: the scoreboard's teams hide it from every other, an ally's too. */
    @GameTest(template = "empty", batch = "teams")
    public static void onlyTeamMatesReadAName(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamAlliances alliances = TeamAlliances.get(server);
        String before = data.setup();
        net.minecraft.world.scores.Team.Visibility own = net.minecraft.world.scores.Team.Visibility.HIDE_FOR_OTHER_TEAMS;
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            net.minecraft.world.scores.Scoreboard board = server.getScoreboard();
            for (int team = 0; team <= 2; team++) {
                helper.assertTrue(board.getPlayerTeam("hivecraft_" + team).getNameTagVisibility() == own, "team " + team + "'s name tags are for its own players, from the world's start");
            }
            board.getPlayerTeam("hivecraft_1").setNameTagVisibility(net.minecraft.world.scores.Team.Visibility.ALWAYS);
            Teams.follow(server);
            helper.assertTrue(board.getPlayerTeam("hivecraft_1").getNameTagVisibility() == own, "name tags switched back on by hand are hidden again");

            // allied teams stay teams of their own on the scoreboard, so an ally reads no name either; and a team made later hides its names like the rest
            alliances.clear();
            data.setSetup(endings("\"team_switching\": \"off\"", "\"defeated_players\": \"reassign\", \"defeated_players_join\": \"smallest\""));
            Teams.started(server);
            net.minecraft.world.scores.PlayerTeam reds = board.getPlayerTeam("hivecraft_1");
            net.minecraft.world.scores.PlayerTeam blues = board.getPlayerTeam("hivecraft_2");
            helper.assertTrue(reds != null && blues != null && reds != blues && reds.getNameTagVisibility() == own && blues.getNameTagVisibility() == own,
                    "two allied teams are two teams on the scoreboard, each hiding its names from the other");
            helper.assertTrue(board.getPlayerTeam("hivecraft_3").getNameTagVisibility() == own, "a team the first setup had not hides its names too");
            // a player's map shows them the players of their own team alone
            helper.assertTrue(Teams.sameBoardTeam(reds.getName(), "hivecraft_1") && !Teams.sameBoardTeam(reds.getName(), blues.getName()), "a team mate is on the map, and an ally, who is of another team, is not");
            helper.assertTrue(!Teams.sameBoardTeam(null, reds.getName()) && !Teams.sameBoardTeam(reds.getName(), null) && !Teams.sameBoardTeam(null, null), "a viewer on no team is shown nobody, and a player on none is shown to nobody");
            helper.assertTrue(!Teams.sameBoardTeam("friends", "friends"), "a scoreboard team that is none of the game's shows nobody either");
        } finally {
            alliances.clear();
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** The app renames a team: the name is the team's wherever the game says it, is kept through a restart, and no two teams share one. */
    @GameTest(template = "empty", batch = "teams")
    public static void theAppRenamesATeam(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        String before = data.setup();
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            helper.assertTrue(rename(server, 1, "  Crimson Hive ").ok(), "the app's order renames a team");
            helper.assertTrue(Teams.byNumber(1).name().equals("Crimson Hive") && Teams.name(server, Teams.id(1)).equals("Crimson Hive"), "the team has the name, trimmed, which its chests show");
            helper.assertTrue(server.getScoreboard().getPlayerTeam("hivecraft_1").getDisplayName().getString().equals("Crimson Hive"), "and so has its team on the scoreboard");
            helper.assertTrue(Teams.roster(server).get(1).getAsJsonObject().get("name").getAsString().equals("Crimson Hive"), "the app is told it with the teams from then on");
            helper.assertTrue(rename(server, 1, "Crimson Hive").ok(), "the same order again is no trouble");

            AppOrders.Outcome taken = rename(server, 2, "crimson HIVE");
            helper.assertTrue(!taken.ok() && !taken.message().isEmpty() && Teams.byNumber(2).name().equals("Blues"), "another team cannot take the name, however it is typed");
            helper.assertTrue(!rename(server, 2, "fallen").ok(), "nor the name of the team of the defeated");
            helper.assertTrue(!rename(server, 0, "Ghosts").ok() && !rename(server, 4, "Ghosts").ok(), "the team of the defeated is not renamed, nor a team there is none of");
            helper.assertTrue(!rename(server, 2, "   ").ok() && !rename(server, 2, "x".repeat(41)).ok() && rename(server, 2, "x".repeat(40)).ok(), "a name is 1 to 40 characters");

            Teams.started(server); // as a restart: the setup still says Reds
            helper.assertTrue(Teams.byNumber(1).name().equals("Crimson Hive"), "a restart does not bring the setup's name back");
            TeamRoster again = TeamRoster.load(roster.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue("Crimson Hive".equals(again.renamed(1, "Reds")), "the name is kept in the world's save");
            data.setSetup(SETUP.replace("\"Reds\"", "\"Scarlets\""));
            Teams.started(server);
            helper.assertTrue(Teams.byNumber(1).name().equals("Scarlets") && roster.renamed(1, "Scarlets") == null, "a setup that names the team anew is followed again");
        } finally {
            roster.renamed(1, ""); // lets the names given here go
            roster.renamed(2, "");
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    private static AppOrders.Outcome rename(MinecraftServer server, int team, String name) {
        com.google.gson.JsonObject order = new com.google.gson.JsonObject();
        order.addProperty("id", 1);
        order.addProperty("kind", "rename");
        order.addProperty("team", team);
        order.addProperty("name", name);
        return AppOrders.apply(server, order);
    }

    /** The setup for the tests of switching and defeat: three teams of two players at most, with what the setup says of each. */
    private static String endings(String switching, String defeated) {
        return """
                {"teams": {"new_players": "smallest", "max_players_per_team": 2, "alliances": true, %s, %s,
                  "starting_alliances": [{"name": "Alpha", "teams": [1, 2]}],
                  "teams": [{"team": 1, "name": "Reds", "colour": "red", "reserved_for": ["Kept"]}, {"team": 2, "name": "Blues", "colour": "blue"},
                            {"team": 3, "name": "Greens", "colour": "green"}]}}""".formatted(switching, defeated);
    }

    /** A defeated team's players go where the setup sends them, the team takes nobody after, and players switch only where the setup lets them. */
    @GameTest(template = "empty", batch = "teams")
    public static void theDefeatedGoWhereTheSetupSendsThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamAlliances alliances = TeamAlliances.get(server);
        String before = data.setup();
        java.util.UUID ann = java.util.UUID.randomUUID();
        java.util.UUID bob = java.util.UUID.randomUUID();
        java.util.UUID cat = java.util.UUID.randomUUID();
        java.util.UUID dan = java.util.UUID.randomUUID();
        Runnable begin = () -> {
            for (int team = 1; team <= 3; team++) roster.setDefeated(team, false);
            alliances.clear();
            Teams.started(server);
            roster.put(ann, "Ann", 1);
            roster.put(bob, "Bob", 1);
            roster.put(cat, "Cat", 2);
            roster.remove(dan);
        };
        String toTheDefeated = "\"defeated_players\": \"defeated_team\", \"defeated_team\": {\"name\": \"Fallen\", \"players\": \"spectate\"}";
        try {
            data.setSetup(endings("\"team_switching\": \"on\"", toTheDefeated));
            begin.run();
            helper.assertTrue(Teams.switchRefusal(roster, cat, "Cat", 3) == null, "with switching on, a player may move to a team with room");
            helper.assertTrue("hivecraft.team.full".equals(Teams.switchRefusal(roster, cat, "Cat", 1)) && "hivecraft.switch.same".equals(Teams.switchRefusal(roster, cat, "Cat", 2)),
                    "but not to a full one, or their own");
            helper.assertTrue("hivecraft.team.unknown".equals(Teams.switchRefusal(roster, cat, "Cat", 0)) && "hivecraft.switch.no_team".equals(Teams.switchRefusal(roster, dan, "Dan", 3)),
                    "nor to the team of the defeated, nor from no team");

            helper.assertTrue(Teams.defeat(server, 1) && !Teams.defeat(server, 1) && !Teams.defeat(server, 0) && !Teams.defeat(server, 9), "a team is defeated once, and only a team that plays");
            helper.assertTrue(roster.isDefeated(1) && roster.teamOf(ann) == Teams.DEFEATED && roster.teamOf(bob) == Teams.DEFEATED, "its players go to the team of the defeated");
            helper.assertTrue(alliances.of(1) == null && alliances.of(2) == null, "it leaves its alliance, which with one team left is none");
            helper.assertTrue(Teams.roster(server).get(1).getAsJsonObject().get("defeated").getAsBoolean() && !Teams.roster(server).get(2).getAsJsonObject().has("defeated"), "the app is told it is defeated");
            helper.assertTrue(!Teams.room(roster, Teams.byNumber(1), dan, "Dan") && "hivecraft.team.is_defeated".equals(Teams.switchRefusal(roster, cat, "Cat", 1)), "a defeated team takes nobody");
            helper.assertTrue(Teams.placeFor(roster, dan, "Dan") == 3 && Teams.placeFor(roster, java.util.UUID.randomUUID(), "Kept") != 1,
                    "a new player goes to a team still playing, and so does one a place was kept for on the defeated team");
            helper.assertTrue("hivecraft.switch.no_team".equals(Teams.switchRefusal(roster, ann, "Ann", 3)), "the defeated do not switch back into the game");

            for (String[] rule : new String[][] {{"off", "off"}, {"limited\", \"team_switching_limit\": \"host", "host"}, {"limited\", \"team_switching_limit\": \"losing_team", "losing"}}) {
                data.setSetup(endings("\"team_switching\": \"" + rule[0] + "\"", toTheDefeated));
                begin.run();
                helper.assertTrue(("hivecraft.switch." + rule[1]).equals(Teams.switchRefusal(roster, cat, "Cat", 3)), "switching " + rule[1] + ": a player does not move themselves");
            }

            data.setSetup(endings("\"team_switching\": \"off\"", "\"defeated_players\": \"reassign\", \"defeated_players_join\": \"smallest\""));
            begin.run();
            Teams.defeat(server, 1);
            helper.assertTrue(roster.teamOf(ann) == 3 && roster.teamOf(bob) == 2, "sent to the smallest team, the defeated are spread over the teams still playing");

            data.setSetup(endings("\"team_switching\": \"off\"", "\"defeated_players\": \"reassign\", \"defeated_players_join\": \"choose\""));
            begin.run();
            Teams.defeat(server, 1);
            helper.assertTrue(roster.teamOf(ann) == TeamRoster.NONE && Teams.mayPick(roster, ann) && !Teams.mayPick(roster, dan), "left to pick, the defeated are on no team and may pick one, as a new player here may not");
            helper.assertTrue(Teams.placeFor(roster, ann, "Ann") == TeamRoster.NONE && Teams.placeFor(roster, dan, "Dan") == 3, "and are not placed by the rule for new players");
            TeamRoster again = TeamRoster.load(roster.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.isDefeated(1) && "choose".equals(again.awaiting(ann)) && again.teamOf(cat) == 2, "who is defeated and who is picking come back from saving");
            roster.put(ann, "Ann", 2);
            helper.assertTrue(roster.awaiting(ann) == null, "a player who has picked waits no more");

            data.setSetup(endings("\"team_switching\": \"off\"", "\"defeated_players\": \"reassign\", \"defeated_players_join\": \"host\""));
            begin.run();
            Teams.defeat(server, 1);
            helper.assertTrue(roster.teamOf(bob) == TeamRoster.NONE && !Teams.mayPick(roster, bob) && Teams.placeFor(roster, bob, "Bob") == TeamRoster.NONE, "left to the host, they wait for the host");
        } finally {
            for (java.util.UUID player : List.of(ann, bob, cat, dan)) roster.remove(player);
            for (int team = 1; team <= 3; team++) roster.setDefeated(team, false);
            alliances.clear();
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    private static boolean ordered(MinecraftServer server, String order) {
        return AppOrders.apply(server, com.google.gson.JsonParser.parseString(order).getAsJsonObject()).ok();
    }

    /** What is asked for in the app is carried out by the game's own rules, or refused by them. */
    @GameTest(template = "empty", batch = "teams")
    public static void theAppsOrdersGoByTheGamesRules(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamAlliances alliances = TeamAlliances.get(server);
        String before = data.setup();
        java.util.UUID ann = java.util.UUID.randomUUID();
        java.util.UUID bob = java.util.UUID.randomUUID();
        java.util.UUID cat = java.util.UUID.randomUUID();
        try {
            data.setSetup("""
                    {"teams": {"max_players_per_team": 2, "team_switching": "on", "alliances": true, "spectators": true,
                               "max_starting_spectators": 1, "defeated_team": {"name": "Out"},
                               "teams": [{"team": 1, "name": "Reds", "colour": "red"}, {"team": 2, "name": "Blues", "colour": "blue"},
                                         {"team": 3, "name": "Greens", "colour": "green"}]}}""");
            alliances.clear();
            Teams.started(server);
            roster.put(ann, "OrdAnn", 1);
            roster.put(bob, "OrdBob", 1);
            roster.put(cat, "OrdCat", 2);

            helper.assertTrue(!ordered(server, "{\"id\": 1, \"kind\": \"move\", \"player\": \"OrdCat\", \"team\": 1, \"by\": \"host\"}") && roster.teamOf(cat) == 2,
                    "the host's move to a full team is refused");
            helper.assertTrue(!ordered(server, "{\"id\": 2, \"kind\": \"move\", \"player\": \"OrdCat\", \"team\": 9, \"by\": \"host\"}"), "and so is one to no team");
            helper.assertTrue(ordered(server, "{\"id\": 3, \"kind\": \"move\", \"player\": \"ordbob\", \"team\": 2, \"by\": \"player\"}") && roster.teamOf(bob) == 2,
                    "a player moves themself where switching is on, whatever the case of their name");
            helper.assertTrue(!ordered(server, "{\"id\": 4, \"kind\": \"move\", \"player\": \"OrdAnn\", \"team\": 0, \"by\": \"player\"}") && roster.teamOf(ann) == 1,
                    "but not to the team of the defeated");

            helper.assertTrue(!ordered(server, "{\"id\": 5, \"kind\": \"leader\", \"team\": 1, \"player\": \"OrdBob\"}"), "a leader is one of the team's players");
            helper.assertTrue(ordered(server, "{\"id\": 6, \"kind\": \"leader\", \"team\": 2, \"player\": \"OrdBob\"}")
                    && Teams.leader(roster, Teams.byNumber(2)).id().equals(bob), "and is named");

            helper.assertTrue(ordered(server, "{\"id\": 20, \"kind\": \"ally_offer\", \"team\": 1, \"to\": 2}") && alliances.offersTo(2).contains(1), "an offer is made");
            helper.assertTrue(ordered(server, "{\"id\": 21, \"kind\": \"ally_withdraw\", \"team\": 1, \"to\": 2}") && alliances.offersTo(2).isEmpty(), "and withdrawn");
            helper.assertTrue(!ordered(server, "{\"id\": 22, \"kind\": \"ally_withdraw\", \"team\": 1, \"to\": 2}"), "once");
            helper.assertTrue(ordered(server, "{\"id\": 7, \"kind\": \"ally_offer\", \"team\": 1, \"to\": 2}") && !alliances.allied(1, 2), "an offer is made again");
            helper.assertTrue(ordered(server, "{\"id\": 8, \"kind\": \"ally_offer\", \"team\": 2, \"to\": 1}") && alliances.allied(1, 2), "and taken up");
            helper.assertTrue(ordered(server, "{\"id\": 9, \"kind\": \"ally_leave\", \"team\": 1}") && !alliances.allied(1, 2), "a team leaves its alliance");
            helper.assertTrue(!ordered(server, "{\"id\": 10, \"kind\": \"ally_leave\", \"team\": 1}"), "once");
            helper.assertTrue(ordered(server, "{\"id\": 11, \"kind\": \"ally_set\", \"team\": 3, \"alliance\": \"Bravo\"}") && "Bravo".equals(alliances.of(3)), "the host puts a team in an alliance");
            helper.assertTrue(ordered(server, "{\"id\": 12, \"kind\": \"ally_set\", \"team\": 3, \"alliance\": null}") && alliances.of(3) == null, "and in none");

            com.google.gson.JsonObject clock = com.whileytrue.hivecraft.world.Countdowns.clock(server);
            helper.assertTrue(clock.get("day").getAsLong() >= 1 && clock.get("time").getAsLong() >= 0 && clock.get("time").getAsLong() < 24000,
                    "the app is told the day of the world and the time of it");

            com.whileytrue.hivecraft.chest.TeamChestStorage.get(server).stash(Teams.byNumber(1).id()).items
                    .setItem(2, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 7));
            com.google.gson.JsonObject held = com.whileytrue.hivecraft.world.TeamReport.holdings(server).get(0).getAsJsonObject();
            com.google.gson.JsonObject slot = held.getAsJsonObject("chest").getAsJsonArray("slots").get(0).getAsJsonObject();
            helper.assertTrue(held.get("team").getAsInt() == 1 && slot.get("slot").getAsInt() == 2 && slot.get("count").getAsInt() == 7
                    && slot.get("item").getAsString().equals("minecraft:iron_ingot"), "the app is told what is in a team's chest");
            helper.assertTrue(!held.getAsJsonObject("hive").get("founded").getAsBoolean() && held.getAsJsonObject("hive").getAsJsonArray("modules").isEmpty(),
                    "and that a team with no hive has none, and no modules");
            // a component the team holds is one it has made, and stays made when it is gone
            com.whileytrue.hivecraft.chest.TeamChestStorage.get(server).stash(Teams.byNumber(1).id()).items
                    .setItem(3, new net.minecraft.world.item.ItemStack(com.whileytrue.hivecraft.hive.HiveMind.COMPONENT_ITEMS.get("power").get()));
            com.whileytrue.hivecraft.world.TeamReport.holdings(server);
            com.whileytrue.hivecraft.chest.TeamChestStorage.get(server).stash(Teams.byNumber(1).id()).items.clearContent();
            com.google.gson.JsonArray made = com.whileytrue.hivecraft.world.TeamReport.holdings(server).get(0).getAsJsonObject().getAsJsonObject("hive").getAsJsonArray("components");
            helper.assertTrue(made.contains(new com.google.gson.JsonPrimitive("power")) && !made.contains(new com.google.gson.JsonPrimitive("computer")),
                    "the app is told which of the HiveMind's components a team has made, though it holds them no longer");
            com.google.gson.JsonArray limited = com.whileytrue.hivecraft.world.TeamReport.holdings(server).get(0).getAsJsonObject().getAsJsonArray("limits");
            helper.assertTrue(limited.size() == com.whileytrue.hivecraft.world.TeamLimits.Kind.values().length + 2
                    && limited.get(limited.size() - 2).getAsJsonObject().get("kind").getAsString().equals("pocket_computer")
                    && limited.get(limited.size() - 1).getAsJsonObject().get("kind").getAsString().equals("trespass_potion")
                    && limited.get(0).getAsJsonObject().get("kind").getAsString().equals("chest") && limited.get(0).getAsJsonObject().get("count").getAsInt() >= 0
                    && limited.get(0).getAsJsonObject().get("limit").getAsInt() >= 0, "the app is told what a team has of everything it may have only so many of");
            // and the waypoints the app lists reach those they are for: a player's own, and their team's
            com.google.gson.JsonArray listed = com.whileytrue.hivecraft.world.AppLink.waypoints("{\"status\": \"ok\", \"waypoints\": ["
                    + "{\"id\": 1, \"name\": \"Mine\", \"rgb\": 255, \"dimension\": \"overworld\", \"x\": 5, \"z\": -6, \"scope\": \"personal\", \"owner\": \"steve\", \"team\": null},"
                    + "{\"id\": 2, \"name\": \"Ours\", \"rgb\": 1, \"dimension\": \"overworld\", \"x\": 1, \"z\": 2, \"scope\": \"team\", \"owner\": \"alex\", \"team\": 1},"
                    + "{\"id\": 3, \"name\": \"Theirs\", \"rgb\": 1, \"dimension\": \"overworld\", \"x\": 1, \"z\": 2, \"scope\": \"team\", \"owner\": \"casey\", \"team\": 2}]}");
            com.google.gson.JsonArray steves = com.whileytrue.hivecraft.world.AppWaypoints.theirs(listed, "Steve", 1);
            helper.assertTrue(steves.size() == 2 && steves.get(0).getAsJsonObject().get("name").getAsString().equals("Mine") && steves.get(1).getAsJsonObject().get("name").getAsString().equals("Ours")
                    && steves.get(0).getAsJsonObject().get("dimension").getAsString().equals("minecraft:overworld"), "a player is shown their own waypoints and their team's");
            helper.assertTrue(com.whileytrue.hivecraft.world.AppWaypoints.theirs(listed, "Dana", TeamRoster.NONE).isEmpty() && com.whileytrue.hivecraft.world.AppLink.waypoints("{\"status\": \"ok\"}") == null,
                    "and nobody else's; an app that lists none says nothing");
            // mod 2.74.0: global waypoints, hidden ones, icons, deaths and hidden waystones
            String answer = "{\"status\": \"ok\", \"waypoints\": ["
                    + "{\"id\": 4, \"name\": \"Spawn\", \"rgb\": 2, \"dimension\": \"overworld\", \"x\": 0, \"z\": 0, \"scope\": \"global\", \"owner\": \"casey\", \"team\": null, \"icon\": \"star\", \"category\": null, \"hidden_for\": [\"dana\"]},"
                    + "{\"id\": 5, \"name\": \"Base\", \"rgb\": 3, \"dimension\": \"overworld\", \"x\": 9, \"z\": 9, \"scope\": \"team\", \"owner\": \"alex\", \"team\": 1, \"icon\": \"house\", \"category\": \"Homes\", \"hidden_for\": [\"steve\"]},"
                    + "{\"id\": 6, \"name\": \"Odd\", \"rgb\": 3, \"dimension\": \"overworld\", \"x\": 9, \"z\": 9, \"scope\": \"team\", \"owner\": \"alex\", \"team\": 1, \"icon\": \"rocket\"}],"
                    + "\"deaths\": [{\"id\": 7, \"player\": \"Alex\", \"dimension\": \"minecraft:the_nether\", \"x\": 1, \"y\": 40, \"z\": -2, \"name\": \"Alex\", \"name_stamped\": \"Alex, Day 3, 14:20\","
                    + " \"show_to\": [\"steve\", \"alex\"], \"stamped_for\": [\"alex\"]}],"
                    + "\"waystones_hidden\": {\"steve\": [\"stone-one\"]}}";
            com.google.gson.JsonArray marks = com.whileytrue.hivecraft.world.AppLink.waypoints(answer);
            com.google.gson.JsonArray died = com.whileytrue.hivecraft.world.AppLink.deaths(answer);
            com.google.gson.JsonObject stones = com.whileytrue.hivecraft.world.AppLink.waystonesHidden(answer);
            com.google.gson.JsonObject steve = com.whileytrue.hivecraft.world.AppWaypoints.told(marks, died, stones, "Steve", 1);
            com.google.gson.JsonArray seen = steve.getAsJsonArray("waypoints");
            helper.assertTrue(seen.size() == 3 && seen.get(0).getAsJsonObject().get("name").getAsString().equals("Spawn") && seen.get(0).getAsJsonObject().get("icon").getAsString().equals("star")
                    && !seen.get(0).getAsJsonObject().has("category"), "a global waypoint is everyone's, with its icon; the team's one he has hidden is not told him");
            helper.assertTrue(seen.get(1).getAsJsonObject().get("icon").getAsString().equals("pin"), "an icon the game does not know, or none, is a pin");
            com.google.gson.JsonObject death = seen.get(2).getAsJsonObject();
            helper.assertTrue(death.get("name").getAsString().equals("Alex") && death.get("icon").getAsString().equals("skull") && death.get("y").getAsInt() == 40
                    && death.get("dimension").getAsString().equals("minecraft:the_nether"), "a death he is shown is a waypoint with a skull, where it happened");
            helper.assertTrue(steve.getAsJsonArray("waystones_hidden").size() == 1 && steve.getAsJsonArray("waystones_hidden").get(0).getAsString().equals("stone-one"), "and his game is told the waystones he has hidden");
            com.google.gson.JsonObject alex = com.whileytrue.hivecraft.world.AppWaypoints.told(marks, died, stones, "ALEX", 1);
            helper.assertTrue(alex.getAsJsonArray("waypoints").size() == 4 && alex.getAsJsonArray("waypoints").get(1).getAsJsonObject().get("category").getAsString().equals("Homes")
                    && alex.getAsJsonArray("waypoints").get(3).getAsJsonObject().get("name").getAsString().equals("Alex, Day 3, 14:20") && alex.getAsJsonArray("waystones_hidden").isEmpty(),
                    "a team mate who hid nothing has the team's too, the death with when it was, as she chose, and no waystone hidden");
            com.google.gson.JsonObject dana = com.whileytrue.hivecraft.world.AppWaypoints.told(marks, died, stones, "Dana", 2);
            helper.assertTrue(dana.getAsJsonArray("waypoints").isEmpty(), "one who hid the global waypoint, and is shown no death, has nothing");
            helper.assertTrue(com.whileytrue.hivecraft.world.AppLink.deaths("{\"status\": \"ok\"}").isEmpty() && com.whileytrue.hivecraft.world.AppLink.waystonesHidden("not json").size() == 0, "an app that says neither says nothing");

            // the world's waystones as the app is told them
            com.whileytrue.hivecraft.compat.WaystoneReport.Known known = new com.whileytrue.hivecraft.compat.WaystoneReport.Known();
            known.seen("Steve", java.util.Set.of("a", "b"));
            known.seen("Alex", java.util.Set.of("a"));
            known.seen("Steve", java.util.Set.of("a")); // he has broken with b since
            java.util.List<com.whileytrue.hivecraft.compat.WaystoneReport.Stone> world = java.util.List.of(
                    new com.whileytrue.hivecraft.compat.WaystoneReport.Stone("a", "Hill", "minecraft:overworld", 1, 64, 2, false),
                    new com.whileytrue.hivecraft.compat.WaystoneReport.Stone("b", "Lost", "minecraft:overworld", 5, 64, 5, false),
                    new com.whileytrue.hivecraft.compat.WaystoneReport.Stone("c", "Market", "minecraft:overworld", 9, 70, 9, true));
            com.google.gson.JsonArray toldStones = com.whileytrue.hivecraft.compat.WaystoneReport.told(world, known);
            helper.assertTrue(toldStones.size() == 2 && toldStones.get(0).getAsJsonObject().get("id").getAsString().equals("c") && toldStones.get(0).getAsJsonObject().get("global").getAsBoolean()
                    && toldStones.get(0).getAsJsonObject().getAsJsonArray("known_by").isEmpty(), "a global waystone is told first, whoever has found it; one nobody has found is not told");
            helper.assertTrue(toldStones.get(1).getAsJsonObject().get("name").getAsString().equals("Hill") && toldStones.get(1).getAsJsonObject().getAsJsonArray("known_by").size() == 2
                    && toldStones.get(1).getAsJsonObject().get("y").getAsInt() == 64, "a found one is told with where it is and who has found it");
            com.whileytrue.hivecraft.compat.WaystoneReport.Known again = com.whileytrue.hivecraft.compat.WaystoneReport.Known.load(known.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.of("a").size() == 2 && again.of("b").isEmpty(), "who has found which is kept with the world, for the players who are not online");
            helper.assertTrue(com.whileytrue.hivecraft.world.AppLink.claimsDue(toldStones, null, 0) && !com.whileytrue.hivecraft.world.AppLink.claimsDue(toldStones, toldStones, 3)
                    && com.whileytrue.hivecraft.world.AppLink.claimsDue(toldStones, toldStones, 12), "the waystones go with a heartbeat when they have changed, and once a minute");

            helper.assertTrue(ordered(server, "{\"id\": 13, \"kind\": \"spectate\", \"player\": \"OrdAnn\"}") && roster.teamOf(ann) == TeamRoster.SPECTATOR, "a player is made a spectator");
            helper.assertTrue(!ordered(server, "{\"id\": 14, \"kind\": \"spectate\", \"player\": \"OrdCat\"}") && roster.teamOf(cat) == 2, "while there is room for one");

            helper.assertTrue(ordered(server, "{\"id\": 15, \"kind\": \"defeat\", \"team\": 2}") && roster.isDefeated(2) && roster.teamOf(cat) == Teams.DEFEATED,
                    "a team is put out of the game, and its players go where the defeated go");
            helper.assertTrue(!ordered(server, "{\"id\": 16, \"kind\": \"defeat\", \"team\": 2}"), "once");
            helper.assertTrue(ordered(server, "{\"id\": 17, \"kind\": \"restore\", \"team\": 2}") && !roster.isDefeated(2), "and let back in");
            helper.assertTrue(!ordered(server, "{\"id\": 18, \"kind\": \"dance\"}"), "an order the game does not know is refused");
        } finally {
            alliances.clear();
            for (java.util.UUID player : List.of(ann, bob, cat)) roster.remove(player);
            for (int team = 1; team <= 3; team++) roster.setDefeated(team, false);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** A team has one leader: the one the setup names when they are on it, else one of its players, who stays its leader. */
    @GameTest(template = "empty", batch = "teams")
    public static void aTeamHasOneLeader(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        java.util.UUID ann = java.util.UUID.randomUUID();
        java.util.UUID boss = java.util.UUID.randomUUID();
        java.util.UUID cat = java.util.UUID.randomUUID();
        try {
            data.setSetup("""
                    {"teams": {"teams": [{"team": 1, "name": "Reds", "colour": "red", "leader": "Boss"},
                                         {"team": 2, "name": "Blues", "colour": "blue", "leader": "random"}]}}""");
            Teams.started(server);
            TeamRoster roster = new TeamRoster();
            Teams.Team reds = Teams.byNumber(1);
            Teams.Team blues = Teams.byNumber(2);
            helper.assertTrue(reds.leader().equals("boss") && blues.leader().isEmpty() && Teams.leader(roster, reds) == null, "a team with no players has no leader");
            roster.put(ann, "Ann", 1);
            roster.put(boss, "BOSS", 1);
            helper.assertTrue(Teams.leader(roster, reds).id().equals(boss), "the leader the setup names leads, however the name is typed");
            roster.put(boss, "BOSS", 2);
            helper.assertTrue(Teams.leader(roster, reds).id().equals(ann), "when the leader leaves, another of the team's players leads");
            roster.put(boss, "BOSS", 1);
            helper.assertTrue(Teams.leader(roster, reds).id().equals(ann), "and goes on leading");
            roster.setLeader(1, boss);
            helper.assertTrue(Teams.leader(roster, reds).id().equals(boss), "until the host names another");

            roster.put(cat, "Cat", 2);
            roster.put(java.util.UUID.randomUUID(), "Dee", 2);
            java.util.UUID drawn = Teams.leader(roster, blues).id();
            for (int again = 0; again < 20; again++) helper.assertTrue(Teams.leader(roster, blues).id().equals(drawn), "a leader drawn at random stays the leader");
            TeamRoster saved = TeamRoster.load(roster.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(drawn.equals(saved.leader(2)) && boss.equals(saved.leader(1)), "who leads comes back from saving");
        } finally {
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** Teams start in the setup's alliances, and change them only where the setup lets them. */
    @GameTest(template = "empty", batch = "teams")
    public static void teamsAllyAsTheSetupLets(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamAlliances alliances = TeamAlliances.get(server);
        String before = data.setup();
        String setup = """
                {"teams": {"alliances": true, "alliance_changing": true,
                  "starting_alliances": [{"name": "Alpha", "teams": [1, 2]}],
                  "teams": [{"team": 1, "name": "Reds", "colour": "red"}, {"team": 2, "name": "Blues", "colour": "blue"},
                            {"team": 3, "name": "Greens", "colour": "green"}, {"team": 4, "name": "Golds", "colour": "gold"}],
                  "defeated_team": {"name": "Fallen"}}}""";
        try {
            alliances.clear(); // the test world is kept from run to run
            data.setSetup(setup);
            Teams.started(server);
            helper.assertTrue(alliances.allied(1, 2) && alliances.allied(2, 1) && !alliances.allied(1, 3) && !alliances.allied(1, 1), "the game begins with the setup's alliances");
            helper.assertTrue("Alpha".equals(alliances.of(1)) && alliances.of(3) == null && alliances.allies(1).equals(java.util.Set.of(2)), "a team is in its alliance, or in none");
            helper.assertTrue(Teams.roster(server).get(1).getAsJsonObject().get("alliance").getAsString().equals("Alpha")
                    && !Teams.roster(server).get(3).getAsJsonObject().has("alliance"), "the app is told a team's alliance");

            helper.assertTrue(alliances.offer(3, 1) == TeamAlliances.Result.OFFERED && !alliances.allied(3, 1), "one team's offer allies nobody");
            helper.assertTrue(alliances.offersTo(1).equals(java.util.Set.of(3)), "the offer waits for the other team");
            helper.assertTrue(alliances.offer(1, 3) == TeamAlliances.Result.ALLIED && alliances.allied(3, 2), "taken up, the team in no alliance joins the other's");
            helper.assertTrue(alliances.offer(1, 3) == TeamAlliances.Result.ALREADY && alliances.offer(1, 0) == TeamAlliances.Result.NO_SUCH_TEAM
                    && alliances.offer(1, 9) == TeamAlliances.Result.NO_SUCH_TEAM, "allies cannot ally again, and nobody allies with the defeated or a team that is not");
            helper.assertTrue(alliances.leave(4) == TeamAlliances.Result.NOT_ALLIED && alliances.leave(2) == TeamAlliances.Result.LEFT
                    && !alliances.allied(1, 2) && alliances.allied(1, 3), "a team leaves, and the rest stay allied");
            helper.assertTrue(alliances.offer(2, 4) == TeamAlliances.Result.OFFERED && alliances.offer(4, 2) == TeamAlliances.Result.ALLIED
                    && "Bravo".equals(alliances.of(4)), "two teams in no alliance start a new one, under the first name not in use");
            helper.assertTrue(alliances.offer(1, 4) == TeamAlliances.Result.BOTH_ALLIED, "teams of two alliances cannot ally until one leaves its own");
            helper.assertTrue(alliances.leave(3) == TeamAlliances.Result.LEFT && alliances.of(1) == null, "a team left alone in an alliance is in none");

            TeamAlliances again = TeamAlliances.load(alliances.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.allied(2, 4) && !again.allied(1, 3), "the alliances come back from saving as they went in");
            Teams.started(server);
            helper.assertTrue(alliances.allied(2, 4) && !alliances.allied(1, 2), "the starting alliances are taken once: a later start keeps what the teams made of them");

            data.setSetup(setup.replace("\"alliance_changing\": true", "\"alliance_changing\": false"));
            Teams.started(server);
            helper.assertTrue(alliances.offer(1, 3) == TeamAlliances.Result.FIXED && alliances.leave(2) == TeamAlliances.Result.FIXED && alliances.allied(2, 4), "where alliances cannot change, the teams change none");
            alliances.put(1, "Bravo");
            helper.assertTrue(alliances.allied(1, 2) && alliances.allied(1, 4), "but the host still can");

            data.setSetup(setup.replace("\"alliances\": true", "\"alliances\": false"));
            Teams.started(server);
            helper.assertTrue(!alliances.allied(2, 4) && alliances.of(2) == null && alliances.offer(1, 3) == TeamAlliances.Result.OFF, "a world with alliances off has none");
        } finally {
            alliances.clear();
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** The setup of {@link #SETUP}'s teams with the rules for joining: the Reds keep two places, a team has two players at most. */
    private static String rules(String newPlayers, int maxPlayers, int spectators) {
        return """
                {"teams": {"friendly_fire": false, "new_players": "%s", "max_players": %d, "max_players_per_team": 2, "spectators": %s, "max_starting_spectators": %d,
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
            helper.assertTrue(!server.getScoreboard().getPlayerTeam("hivecraft_1").isAllowFriendlyFire(), "with friendly fire off, team mates cannot hurt each other");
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

package com.whileytrue.hivecraft.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamAlliances;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;
import dev.ftb.mods.ftbteams.api.TeamRank;
import dev.ftb.mods.ftbteams.api.property.TeamProperties;
import dev.ftb.mods.ftbteams.data.PartyTeam;
import dev.ftb.mods.ftbteams.data.TeamManagerImpl;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the game's teams as FTB Teams parties (compat/FtbParties), against the real FTB Teams,
 * which the development runs have: {@code gradlew runGameTestServer} in mod/. The players are four that
 * FTB Teams is told have logged in; none is online, so what an online player is sent is not covered, and
 * neither is FTB Chunks refusing a claim on its own screen.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class FtbPartyTests {
    private static final String SETUP = """
            {"teams": {"alliances": true, "teams": [
                {"team": 1, "name": "Reds", "colour": "red", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "hive": true}]}}""";
    private static final int RED = 0xFF5555;

    private static PartyTeam party(TeamManagerImpl manager, UUID player) {
        return manager.getTeamForPlayerID(player).orElse(null) instanceof PartyTeam party ? party : null;
    }

    /** Each team is one party of its players, and whatever is changed in FTB Teams is put back. */
    @GameTest(template = "empty", batch = "ftb_parties")
    public static void partiesFollowTheRoster(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamManagerImpl manager = (TeamManagerImpl) FTBTeamsAPI.api().getManager();
        CommandSourceStack console = server.createCommandSourceStack().withSuppressedOutput();
        String before = data.setup();
        UUID ann = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID cat = UUID.randomUUID();
        UUID dan = UUID.randomUUID();
        manager.playerLoggedIn(null, ann, "Ann");
        manager.playerLoggedIn(null, bob, "Bob");
        manager.playerLoggedIn(null, cat, "Cat");
        manager.playerLoggedIn(null, dan, "Dan");
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            roster.put(ann, "Ann", 1);
            roster.put(bob, "Bob", 1);
            roster.put(cat, "Cat", 2);
            Teams.follow(server);
            PartyTeam reds = party(manager, ann);
            PartyTeam blues = party(manager, cat);
            helper.assertTrue(reds != null && reds == party(manager, bob), "a team's players are in one party");
            helper.assertTrue(reds.getDisplayName().equals("Reds") && (reds.getColor() & 0xFFFFFF) == RED, "which has the team's name and colour");
            helper.assertTrue(blues != null && blues != reds && party(manager, dan) == null, "another team has another, and a player on no team has none");
            UUID redsId = reds.getId();

            reds.leave(bob);
            helper.assertTrue(party(manager, bob) == null, "a player can still leave in FTB Teams");
            Teams.follow(server);
            helper.assertTrue(party(manager, bob) == reds, "and is put back");

            reds.leave(bob);
            blues.join(null, new GameProfile(bob, "Bob"));
            Teams.follow(server);
            helper.assertTrue(party(manager, bob) == reds && blues.getMembers().equals(java.util.Set.of(cat)), "a player who joined another team's party is taken out of it and put back");

            PartyTeam own = manager.createParty(dan, null, "Mine", "", Color4I.rgb(0x123456));
            Teams.follow(server);
            helper.assertTrue(party(manager, dan) == null && !own.isValid(), "a party of a player's own making is disbanded");

            reds.addAlly(console, List.of(new GameProfile(dan, "Dan")));
            reds.setProperty(TeamProperties.DISPLAY_NAME, "Renamed");
            reds.setProperty(TeamProperties.COLOR, Color4I.rgb(0x123456));
            helper.assertTrue(reds.getRankForPlayer(dan) == TeamRank.ALLY, "a party can still be given an ally in FTB Teams");
            Teams.follow(server);
            helper.assertTrue(reds.getRankForPlayer(dan) != TeamRank.ALLY, "who is taken off it");
            helper.assertTrue(reds.getDisplayName().equals("Reds") && (reds.getColor() & 0xFFFFFF) == RED, "and a renamed, recoloured party is the team's again");

            TeamAlliances alliances = TeamAlliances.get(server);
            alliances.put(1, "Alpha");
            alliances.put(2, "Alpha");
            Teams.follow(server);
            helper.assertTrue(reds.getRankForPlayer(cat) == TeamRank.ALLY && blues.getRankForPlayer(ann) == TeamRank.ALLY && blues.getRankForPlayer(bob) == TeamRank.ALLY,
                    "the players of an allied team are a party's allies");
            helper.assertTrue(reds.getRankForPlayer(dan) != TeamRank.ALLY, "and nobody else is");
            alliances.put(2, null);
            Teams.follow(server);
            helper.assertTrue(reds.getRankForPlayer(cat) != TeamRank.ALLY && blues.getRankForPlayer(ann) != TeamRank.ALLY, "until the alliance is over");

            helper.assertTrue(reds.isOwner(ann), "the party is its first player's");
            roster.put(ann, "Ann", 2);
            Teams.follow(server);
            helper.assertTrue(party(manager, ann) == blues, "an owner moved to another team is in that team's party");
            helper.assertTrue(reds.isValid() && reds.getId().equals(redsId) && reds.isOwner(bob), "and the party they left is the same party, handed to a player who stayed");

            roster.put(bob, "Bob", TeamRoster.SPECTATOR);
            Teams.follow(server);
            helper.assertTrue(party(manager, bob) == null && !reds.isValid() && manager.getTeamByID(redsId).isEmpty(), "a party whose last player goes is gone");
            roster.put(bob, "Bob", 1);
            Teams.follow(server);
            helper.assertTrue(party(manager, bob) != null && party(manager, bob).getDisplayName().equals("Reds"), "and the team gets a new one when it has a player again");
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            TeamAlliances.get(server).clear();
            for (UUID player : List.of(ann, bob, cat, dan)) roster.remove(player);
            Teams.follow(server); // while the world still has teams: takes all four out of their parties
            data.setSetup(before);
            Teams.started(server);
        }
        helper.assertTrue(party(manager, ann) == null && party(manager, cat) == null, "players taken off the roster are in no party");
        helper.succeed();
    }

    /** A team's claims are told to the app, and what its leader asks for there is done by FTB Chunks. */
    @GameTest(template = "empty", batch = "ftb_parties")
    public static void theAppClaimsForATeam(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("ftbchunks")) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamManagerImpl manager = (TeamManagerImpl) FTBTeamsAPI.api().getManager();
        String before = data.setup();
        UUID ann = UUID.randomUUID();
        UUID cat = UUID.randomUUID();
        manager.playerLoggedIn(null, ann, "Ann");
        manager.playerLoggedIn(null, cat, "Cat");
        java.util.function.BiFunction<String, String, com.whileytrue.hivecraft.world.AppOrders.Outcome> ask = (kind, rest) ->
                com.whileytrue.hivecraft.world.AppOrders.apply(server, com.google.gson.JsonParser.parseString("{\"kind\": \"" + kind + "\", \"dimension\": \"overworld\", " + rest + "}").getAsJsonObject());
        try {
            data.setSetup("""
                    {"teams": {"claimed_chunks_per_team": 3, "teams": [
                        {"team": 1, "name": "Reds", "colour": "red", "hive": true},
                        {"team": 2, "name": "Blues", "colour": "blue", "hive": true}]}}""");
            Teams.started(server);
            helper.assertTrue(!ask.apply("claim", "\"team\": 1, \"chunks\": [[900, 900]]").ok(), "a team with no player yet claims nothing");
            roster.put(ann, "Ann", 1);
            roster.put(cat, "Cat", 2);
            Teams.follow(server);
            helper.assertTrue(com.whileytrue.hivecraft.compat.AppClaims.name(net.minecraft.world.level.Level.NETHER).equals("the_nether")
                    && com.whileytrue.hivecraft.compat.AppClaims.dimension(server, "overworld") == net.minecraft.world.level.Level.OVERWORLD
                    && com.whileytrue.hivecraft.compat.AppClaims.dimension(server, "nowhere") == null, "a dimension is named as the app's map names it");

            var claimed = ask.apply("claim", "\"team\": 1, \"chunks\": [[900, 900], [901, 900]]");
            helper.assertTrue(claimed.ok() && claimed.message().equals("Claimed 2 chunks for Reds."), "the team's chunks are claimed: " + claimed.message());
            var taken = ask.apply("claim", "\"team\": 2, \"chunks\": [[900, 900], [900, 901]]");
            helper.assertTrue(taken.ok() && taken.message().equals("Claimed 1 of 2 chunks for Blues. 1: another team's."), "a chunk another team holds is not claimed: " + taken.message());
            var full = ask.apply("claim", "\"team\": 1, \"chunks\": [[902, 900], [903, 900]]");
            helper.assertTrue(full.ok() && full.message().equals("Claimed 1 of 2 chunks for Reds. 1: the team may have no more."), "a team claims as many as the setup says: " + full.message());
            helper.assertTrue(!ask.apply("unclaim", "\"team\": 2, \"chunks\": [[900, 900]]").ok() && !ask.apply("load", "\"team\": 2, \"chunks\": [[900, 900]]").ok(),
                    "another team's chunk is not given up or kept loaded");
            helper.assertTrue(!ask.apply("load", "\"team\": 1, \"chunks\": [[950, 950]]").ok(), "only a claimed chunk is kept loaded");
            var loaded = ask.apply("load", "\"team\": 1, \"chunks\": [[900, 900]]");
            helper.assertTrue(loaded.ok() && loaded.message().equals("Reds now keeps 1 chunk loaded."), "a claimed chunk is kept loaded: " + loaded.message());

            com.google.gson.JsonArray told = com.whileytrue.hivecraft.compat.AppClaims.report(server);
            com.google.gson.JsonObject reds = told.get(0).getAsJsonObject();
            java.util.Set<String> places = new java.util.HashSet<>();
            reds.getAsJsonObject("dimensions").getAsJsonArray("overworld").forEach(place -> places.add(place.toString()));
            helper.assertTrue(told.size() == 2 && reds.get("team").getAsInt() == 1 && reds.get("claim_limit").getAsInt() == 3
                    && places.equals(java.util.Set.of("[900,900,1]", "[901,900,0]", "[902,900,0]")), "the app is told what each team holds: " + told);
            helper.assertTrue(told.get(1).getAsJsonObject().getAsJsonObject("dimensions").getAsJsonArray("overworld").toString().equals("[[900,901,0]]"), "and the other team's: " + told);

            helper.assertTrue(ask.apply("unload", "\"team\": 1, \"chunks\": [[900, 900]]").ok() && !ask.apply("unload", "\"team\": 1, \"chunks\": [[900, 900]]").ok(), "a chunk stops being kept loaded once");
            var given = ask.apply("unclaim", "\"team\": 1, \"chunks\": [[900, 900], [901, 900], [902, 900]]");
            helper.assertTrue(given.ok() && given.message().equals("Reds gave up 3 chunks."), "chunks are given up: " + given.message());
            ask.apply("unclaim", "\"team\": 2, \"chunks\": [[900, 901]]");
            helper.assertTrue(com.whileytrue.hivecraft.compat.AppClaims.report(server).get(0).getAsJsonObject().getAsJsonObject("dimensions").size() == 0, "and are the team's no longer");
            // the heartbeat carries the claims when they have changed, and once a minute
            helper.assertTrue(com.whileytrue.hivecraft.world.AppLink.claimsDue(told, null, 1) && !com.whileytrue.hivecraft.world.AppLink.claimsDue(told, told.deepCopy(), 1)
                    && com.whileytrue.hivecraft.world.AppLink.claimsDue(told, told, 12) && !com.whileytrue.hivecraft.world.AppLink.claimsDue(null, null, 99), "claims are sent when new, and once a minute");
        } finally {
            roster.remove(ann);
            roster.remove(cat);
            Teams.follow(server);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }
}

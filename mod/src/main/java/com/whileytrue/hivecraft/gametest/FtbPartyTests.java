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
 * neither is FTB Chunks, which the development runs do not have.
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
}

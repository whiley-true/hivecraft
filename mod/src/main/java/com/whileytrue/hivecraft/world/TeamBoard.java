package com.whileytrue.hivecraft.world;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

/**
 * The game's teams ({@link Teams}) as the game itself knows teams: one scoreboard team for each, named
 * hivecraft_ and its number, with the team's name and colour and its players in it. That is what colours
 * a player's name over their head, in chat and in the player list, and what keeps team mates from hurting
 * each other where the setup has friendly fire off.
 *
 * And it is what hides a player's name from the other teams (since mod 2.74.0): each team's name tags are
 * for its own players only (the game's own "hideForOtherTeams"), so nobody of another team reads over a
 * player's head who they are, however close. An ally is another team, and reads none either. A player in
 * no team here (a spectator, or one not placed yet) sees every name, as the game has it.
 *
 * The scoreboard only follows: whatever is changed on it by hand (/team) is put back the next time this
 * runs, which is every second. A spectator is in no team. Scoreboard teams of other names are left alone.
 */
final class TeamBoard {
    static final String PREFIX = "hivecraft_";

    private TeamBoard() {
    }

    /** Makes the scoreboard's teams the game's: with no teams, takes away any this made before. */
    static void sync(MinecraftServer server, List<Teams.Team> teams, boolean friendlyFire) {
        Scoreboard board = server.getScoreboard();
        TeamRoster roster = TeamRoster.get(server);
        Set<String> ours = new HashSet<>();
        for (Teams.Team team : teams) {
            String id = PREFIX + team.number();
            ours.add(id);
            PlayerTeam shown = board.getPlayerTeam(id);
            if (shown == null) shown = board.addPlayerTeam(id);
            Component name = Component.literal(team.name());
            if (!shown.getDisplayName().equals(name)) shown.setDisplayName(name);
            ChatFormatting colour = ChatFormatting.getByName(team.colourName());
            if (colour == null || !colour.isColor()) colour = ChatFormatting.RESET;
            if (shown.getColor() != colour) shown.setColor(colour);
            if (shown.isAllowFriendlyFire() != friendlyFire) shown.setAllowFriendlyFire(friendlyFire);
            if (shown.getNameTagVisibility() != Team.Visibility.HIDE_FOR_OTHER_TEAMS) shown.setNameTagVisibility(Team.Visibility.HIDE_FOR_OTHER_TEAMS);

            Set<String> players = new HashSet<>();
            for (TeamRoster.Member member : roster.members(team.number())) players.add(member.name());
            for (String player : players) {
                if (board.getPlayersTeam(player) != shown) board.addPlayerToTeam(player, shown);
            }
            for (String player : List.copyOf(shown.getPlayers())) {
                if (!players.contains(player)) board.removePlayerFromTeam(player, shown);
            }
        }
        for (PlayerTeam shown : List.copyOf(board.getPlayerTeams())) {
            if (shown.getName().startsWith(PREFIX) && !ours.contains(shown.getName())) board.removePlayerTeam(shown);
        }
    }
}

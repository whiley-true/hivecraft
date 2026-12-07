package com.whileytrue.hivecraft.compat;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.world.TeamAlliances;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;
import dev.ftb.mods.ftbteams.api.PartyCreationValidator;
import dev.ftb.mods.ftbteams.api.Team;
import dev.ftb.mods.ftbteams.api.TeamRank;
import dev.ftb.mods.ftbteams.api.property.TeamProperties;
import dev.ftb.mods.ftbteams.data.PartyTeam;
import dev.ftb.mods.ftbteams.data.TeamManagerImpl;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

/**
 * The game's teams ({@link Teams}) as FTB Teams parties, for the mods that ask FTB Teams who is with whom:
 * FTB Chunks, whose claims and loaded chunks are a party's. Only loaded with FTB Teams installed.
 *
 * In a world with teams the parties are HiveCraft's and nobody else's:
 *
 *   one party to a team   made for the team's first player FTB Teams has seen, with the team's name and
 *                         colour, and marked with the team's number (hivecraft_team in the party's own
 *                         data), which is how it is found again
 *   its members           the team's players, and no others. A player is moved the moment the roster
 *                         has them elsewhere; a spectator, and a player on no team, is in no party
 *   no parties of their   making one is refused, from the command and from FTB Teams' screen alike; one
 *   own                   that exists all the same is disbanded
 *   its allies            the players of the teams its team is allied with (TeamAlliances), and nobody
 *                         a player added: FTB Chunks lets a party's allies into its claims where the
 *                         party's own settings say allies may
 *
 * FTB Teams cannot be asked to refuse a player who leaves, joins, kicks, renames or recolours: its screen
 * sends those straight to the server and its events come after the fact. So nothing is refused. Every
 * second ({@link Teams#tick}) the parties are put back to what the roster says, and whatever a player
 * changed is undone.
 *
 * A party has to have an owner, who cannot leave it while it has other members, so before an owner is
 * moved the party is handed to another of its members. A party whose last member goes is deleted by FTB
 * Teams, and what was claimed for it with it: a team keeps its claims only while it has a player.
 *
 * A world with no teams is left alone: FTB Teams works there as it does anywhere.
 *
 * This reaches into FTB Teams' own classes (TeamManagerImpl, PartyTeam), which its API does not cover, so
 * check it after an update of FTB Teams: gametest/FtbPartyTests runs it against the real mod.
 */
public final class FtbParties {
    public static final String FTB_TEAMS = "ftbteams";
    /** Where a party keeps the number of the game's team it is, in its own data. */
    static final String TAG = "hivecraft_team";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static String lastProblem = "";

    private FtbParties() {
    }

    public static void register(IEventBus modBus) {
        // FTB Teams has no API to ask until it has been made itself, which may be after this mod
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() ->
                FTBTeamsAPI.api().addPartyCreationValidator(player -> Teams.all().isEmpty() ? PartyCreationValidator.PASS
                        : PartyCreationValidator.CreationResult.fail(Component.translatable("hivecraft.team.ftb.no_parties")))));
        Teams.mirror(FtbParties::reconcile);
    }

    /** Puts FTB Teams' parties back to what the roster says. Nothing happens in a world with no teams. */
    public static void reconcile(MinecraftServer server) {
        if (Teams.all().isEmpty() || !FTBTeamsAPI.api().isManagerLoaded()) return;
        if (!(FTBTeamsAPI.api().getManager() instanceof TeamManagerImpl manager)) return;
        try {
            TeamRoster roster = TeamRoster.get(server);
            TeamAlliances alliances = TeamAlliances.get(server);
            CommandSourceStack console = server.createCommandSourceStack().withSuppressedOutput();

            // the parties there are: one for each of the game's teams is kept, any other is disbanded
            Map<Integer, PartyTeam> parties = new HashMap<>();
            for (Team team : List.copyOf(manager.getTeams())) {
                if (!(team instanceof PartyTeam party)) continue;
                int number = party.getExtraData().contains(TAG) ? party.getExtraData().getInt(TAG) : TeamRoster.NONE;
                if (Teams.byNumber(number) == null || parties.containsKey(number)) party.forceDisband(console);
                else parties.put(number, party);
            }

            // every player FTB Teams has seen: out of a party that is not their team's, and into the one that is
            for (UUID player : List.copyOf(manager.getKnownPlayerTeams().keySet())) {
                int number = roster.teamOf(player);
                Teams.Team team = Teams.byNumber(number); // null for a spectator and a player on no team
                PartyTeam theirs = team == null ? null : parties.get(number);
                if (manager.getTeamForPlayerID(player).orElse(null) instanceof PartyTeam in && in != theirs) {
                    leave(manager, console, roster, in, player);
                    if (!in.isValid()) parties.values().remove(in);
                }
                if (team == null) continue;
                if (theirs == null) {
                    // made for nobody in particular: named as the player's own doing, FTB Teams would ask whether they may
                    theirs = manager.createParty(player, null, team.name(), "", Color4I.rgb(team.colour()));
                    theirs.getExtraData().putInt(TAG, number);
                    theirs.markDirty();
                    parties.put(number, theirs);
                } else if (!theirs.isMember(player)) {
                    theirs.join(server.getPlayerList().getPlayer(player), profile(manager, player));
                }
            }

            // each party as the setup has its team, with its team's allies for allies
            for (Map.Entry<Integer, PartyTeam> entry : parties.entrySet()) {
                Teams.Team team = Teams.byNumber(entry.getKey());
                PartyTeam party = entry.getValue();
                boolean changed = false;
                if (!team.name().equals(party.getDisplayName())) {
                    party.setProperty(TeamProperties.DISPLAY_NAME, team.name());
                    changed = true;
                }
                if ((party.getColor() & 0xFFFFFF) != team.colour()) {
                    party.setProperty(TeamProperties.COLOR, Color4I.rgb(team.colour()));
                    changed = true;
                }
                if (party.isFreeToJoin()) {
                    party.setProperty(TeamProperties.FREE_TO_JOIN, false);
                    changed = true;
                }
                if (changed) {
                    party.markDirty();
                    manager.syncToAll(party);
                }
                // its allies: the players of the teams it is allied with, and nobody a player added
                Set<UUID> allied = new HashSet<>();
                for (int other : alliances.allies(team.number())) {
                    for (TeamRoster.Member member : roster.members(other)) {
                        if (manager.getKnownPlayerTeams().containsKey(member.id())) allied.add(member.id());
                    }
                }
                List<GameProfile> gone = new ArrayList<>();
                party.getPlayersByRank(TeamRank.ALLY).forEach((ally, rank) -> {
                    if (rank == TeamRank.ALLY && !allied.remove(ally)) gone.add(profile(manager, ally));
                });
                if (!gone.isEmpty()) party.removeAlly(console, gone);
                List<GameProfile> come = new ArrayList<>();
                for (UUID ally : allied) come.add(profile(manager, ally));
                if (!come.isEmpty()) party.addAlly(console, come);
            }
            lastProblem = "";
        } catch (CommandSyntaxException | RuntimeException e) {
            // said once, not every second: FTB Teams' parties stay as they are until it can be done
            String problem = String.valueOf(e.getMessage());
            if (!problem.equals(lastProblem)) LOGGER.warn("HiveCraft could not put FTB Teams' parties in step with the game's teams", e);
            lastProblem = problem;
        }
    }

    /** The party that is the game's team of this number, or null: the team has had no player yet, or FTB Teams is not ready. */
    static PartyTeam partyOf(int number) {
        if (!FTBTeamsAPI.api().isManagerLoaded()) return null;
        for (Team team : FTBTeamsAPI.api().getManager().getTeams()) {
            if (team instanceof PartyTeam party && party.getExtraData().contains(TAG) && party.getExtraData().getInt(TAG) == number) return party;
        }
        return null;
    }

    /** Takes a player out of a party, first handing it to another member if it is theirs. */
    private static void leave(TeamManagerImpl manager, CommandSourceStack console, TeamRoster roster, PartyTeam party, UUID player) throws CommandSyntaxException {
        if (party.isOwner(player) && party.getMembers().size() > 1) {
            int number = party.getExtraData().getInt(TAG);
            UUID heir = null;
            for (UUID member : party.getMembers()) {
                if (member.equals(player)) continue;
                if (heir == null || roster.teamOf(member) == number && roster.teamOf(heir) != number) heir = member; // one who is staying, if any
            }
            party.transferOwnership(console, profile(manager, heir));
        }
        party.leave(player);
    }

    private static GameProfile profile(TeamManagerImpl manager, UUID player) {
        return new GameProfile(player, manager.getPlayerName(player).getString());
    }
}

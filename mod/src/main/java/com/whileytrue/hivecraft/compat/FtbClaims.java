package com.whileytrue.hivecraft.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.LiveSettings;
import com.whileytrue.hivecraft.world.SystemSettings;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import dev.architectury.event.CompoundEventResult;
import dev.ftb.mods.ftbchunks.api.ChunkTeamData;
import dev.ftb.mods.ftbchunks.api.ClaimResult;
import dev.ftb.mods.ftbchunks.api.ClaimedChunk;
import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftbchunks.api.event.ClaimedChunkEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Who may claim chunks and keep them loaded, and how many, in a world with teams. FTB Chunks does the
 * claiming and the loading; a team's claims are its FTB Teams party's (FtbParties). Only with both mods
 * installed.
 *
 *   Only a team's leader (Teams.leader) may claim a chunk for it or have one kept loaded. Anyone on
 *   the team may still give one up.
 *   A team may claim claimed_chunks_per_team chunks (the setup's teams).
 *   A team may keep active_chunks_per_team of them loaded (the setup's system; the host can change it
 *   while the world runs, and a smaller number takes nothing away: the team loads no more until it is
 *   under it).
 *
 * FTB Chunks has limits of its own, from its settings file, and shows a team how many it has left: every
 * few seconds each team's are set to the game's, so both say the same. A claim made by the console or a
 * command block, with no player behind it, is let through: so is what a team's leader asks for on the app's
 * Map page (AppClaims), which keeps to the same numbers itself. A world with no teams is left to FTB Chunks.
 */
public final class FtbClaims {
    public static final String FTB_CHUNKS = "ftbchunks";
    static final String LEADER_ONLY = "hivecraft.claim.leader_only";
    static final String CLAIMS_FULL = "hivecraft.claim.full";
    static final String LOADS_FULL = "hivecraft.claim.loads_full";
    private static final int SYNC_EVERY = 100;

    private FtbClaims() {
    }

    public static void register() {
        ClaimedChunkEvent.BEFORE_CLAIM.register((source, chunk) -> before(source, chunk, false));
        ClaimedChunkEvent.BEFORE_LOAD.register((source, chunk) -> before(source, chunk, true));
        NeoForge.EVENT_BUS.addListener(FtbClaims::tick);
    }

    /** How many chunks a team may claim; 0 = the setup does not say. */
    public static int claims(MinecraftServer server) {
        try {
            JsonElement number = JsonParser.parseString(HiveWorldData.get(server).setup()).getAsJsonObject().getAsJsonObject("teams").get("claimed_chunks_per_team");
            return number != null && number.isJsonPrimitive() && number.getAsJsonPrimitive().isNumber() ? Math.max(0, number.getAsInt()) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** How many chunks a team may keep loaded; 0 = the world has no setup. */
    public static int loads(MinecraftServer server) {
        if (HiveWorldData.get(server).setup().isEmpty()) return 0;
        return Math.max(0, LiveSettings.values(server).getOrDefault(SystemSettings.ACTIVE_CHUNKS.id(), 0));
    }

    /** Why this player may not claim, or load, one more chunk for their team; null when they may. */
    public static String refusal(Player player, int has, boolean load) {
        MinecraftServer server = player.getServer();
        Teams.Team team = Teams.byId(Teams.of(player));
        if (server == null || Teams.all().isEmpty() || team == null) return null;
        TeamRoster.Member leader = Teams.leader(TeamRoster.get(server), team);
        if (leader == null || !leader.id().equals(player.getUUID())) return LEADER_ONLY;
        int limit = load ? loads(server) : claims(server);
        return limit > 0 && has >= limit ? load ? LOADS_FULL : CLAIMS_FULL : null;
    }

    private static CompoundEventResult<ClaimResult> before(CommandSourceStack source, ClaimedChunk chunk, boolean load) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return CompoundEventResult.pass();
        ChunkTeamData data = chunk.getTeamData();
        String refusal = refusal(player, load ? data.getForceLoadedChunks().size() : data.getClaimedChunks().size(), load);
        return refusal == null ? CompoundEventResult.pass() : CompoundEventResult.interruptFalse(ClaimResult.customProblem(refusal));
    }

    /** Every few seconds: FTB Chunks' own limits for the teams of the players online are set to the game's. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SYNC_EVERY != 0 || Teams.all().isEmpty() || !FTBChunksAPI.api().isManagerLoaded()) return;
        int claims = claims(server), loads = loads(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (Teams.byId(Teams.of(player)) == null) continue;
            ChunkTeamData data = FTBChunksAPI.api().getManager().getOrCreateData(player);
            if (claims > 0 && data.getMaxClaimChunks() != claims) data.setExtraClaimChunks(claims - (data.getMaxClaimChunks() - data.getExtraClaimChunks()));
            if (loads > 0 && data.getMaxForceLoadChunks() != loads) data.setExtraForceLoadChunks(loads - (data.getMaxForceLoadChunks() - data.getExtraForceLoadChunks()));
        }
    }
}

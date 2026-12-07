package com.whileytrue.hivecraft.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.world.AppOrders;
import com.whileytrue.hivecraft.world.Teams;
import dev.ftb.mods.ftbchunks.api.ChunkTeamData;
import dev.ftb.mods.ftbchunks.api.ClaimResult;
import dev.ftb.mods.ftbchunks.api.ClaimedChunk;
import dev.ftb.mods.ftbchunks.api.ClaimedChunkManager;
import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftbchunks.data.ClaimedChunkImpl;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import dev.ftb.mods.ftbteams.data.PartyTeam;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/**
 * A team's claimed chunks, for the app's Map page: what each team holds is told to the app, and what a
 * team's leader asks for there is done here. FTB Chunks does the claiming and the loading, and a team's
 * claims are its FTB Teams party's (FtbParties). Only with both mods installed.
 *
 *   report    every playing team with how many chunks it may claim and keep loaded (FtbClaims) and the
 *             chunks it has, by dimension as the app's map names it ("overworld"), each [x, z, loaded].
 *             AppLink sends it with a heartbeat when it has changed, and once a minute.
 *   change    an order of the app's (AppOrders): "claim", "unclaim", "load" or "unload" for a team, a
 *             dimension and a list of chunks [x, z]. The app has seen to who asked (the team's leader, or
 *             the host); here each chunk is put to FTB Chunks as the console, which FtbClaims lets
 *             through, so the team's limits (FtbClaims) are kept to here. A chunk another team holds is
 *             left alone: FTB Chunks would let the console take it. Each chunk is done or not by itself, and the answer
 *             says how many were and why the rest were not.
 *
 * A team that has had no player yet has no party, so nothing to claim for: its report is empty and an
 * order for it is refused.
 */
public final class AppClaims {
    private AppClaims() {
    }

    /** A dimension as the app's map names it: "overworld" for minecraft:overworld, the mod's name before one of a mod's. */
    public static String name(ResourceKey<Level> dimension) {
        ResourceLocation id = dimension.location();
        String name = id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) ? id.getPath() : id.getNamespace() + "_" + id.getPath();
        name = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return name.length() > 40 ? name.substring(0, 40) : name;
    }

    /** The dimension of this world the app's map names so, or null. */
    public static ResourceKey<Level> dimension(MinecraftServer server, String name) {
        for (ResourceKey<Level> key : server.levelKeys()) {
            if (name(key).equals(name)) return key;
        }
        return null;
    }

    /** What every playing team has claimed, for the app ("claims"). Empty before FTB Chunks has its data, and in a world with no teams. */
    public static JsonArray report(MinecraftServer server) {
        JsonArray told = new JsonArray();
        if (Teams.all().isEmpty() || !FTBChunksAPI.api().isManagerLoaded()) return told;
        ClaimedChunkManager manager = FTBChunksAPI.api().getManager();
        int claims = FtbClaims.claims(server), loads = FtbClaims.loads(server);
        for (Teams.Team team : Teams.all()) {
            if (team.number() == Teams.DEFEATED) continue;
            JsonObject one = new JsonObject();
            one.addProperty("team", team.number());
            one.addProperty("claim_limit", claims);
            one.addProperty("load_limit", loads);
            Map<String, JsonArray> dimensions = new LinkedHashMap<>();
            PartyTeam party = FtbParties.partyOf(team.number());
            if (party != null) {
                for (ClaimedChunk chunk : manager.getOrCreateData(party).getClaimedChunks()) {
                    JsonArray place = new JsonArray();
                    place.add(chunk.getPos().x());
                    place.add(chunk.getPos().z());
                    place.add(chunk.isForceLoaded() ? 1 : 0);
                    dimensions.computeIfAbsent(name(chunk.getPos().dimension()), name -> new JsonArray()).add(place);
                }
            }
            JsonObject by = new JsonObject();
            dimensions.forEach(by::add);
            one.add("dimensions", by);
            told.add(one);
        }
        return told;
    }

    /** Carries out an order of the app's for a team's claims: each chunk by itself, and a line saying how it went. */
    public static AppOrders.Outcome change(MinecraftServer server, String kind, int number, String dimensionName, JsonArray chunks) {
        Teams.Team team = Teams.byNumber(number);
        if (team == null || number == Teams.DEFEATED) return new AppOrders.Outcome(false, "The game has no team " + number + ".");
        if (!FTBChunksAPI.api().isManagerLoaded()) return new AppOrders.Outcome(false, "FTB Chunks is not ready yet.");
        ResourceKey<Level> dimension = dimension(server, dimensionName);
        if (dimension == null) return new AppOrders.Outcome(false, "This world has no dimension \"" + dimensionName + "\".");
        PartyTeam party = FtbParties.partyOf(number);
        if (party == null) return new AppOrders.Outcome(false, team.name() + " has had no player in the game yet, so it can claim nothing.");
        ClaimedChunkManager manager = FTBChunksAPI.api().getManager();
        ChunkTeamData data = manager.getOrCreateData(party);
        int claims = FtbClaims.claims(server), loads = FtbClaims.loads(server); // 0 = FTB Chunks' own number
        if (data instanceof dev.ftb.mods.ftbchunks.data.ChunkTeamDataImpl impl) impl.updateLimits(); // a party none of whose players has been online since has none worked out
        CommandSourceStack console = server.createCommandSourceStack().withSuppressedOutput();

        int done = 0;
        Map<String, Integer> not = new LinkedHashMap<>(); // why not, and for how many
        for (JsonElement each : chunks) {
            JsonArray place = each.getAsJsonArray();
            ChunkDimPos at = new ChunkDimPos(dimension, place.get(0).getAsInt(), place.get(1).getAsInt());
            ClaimedChunk held = manager.getChunk(at);
            String problem;
            if (held != null && held.getTeamData() != data) {
                problem = "another_teams"; // as the console FTB Chunks would hand it over, or take it away
            } else if (kind.equals("claim") && held == null && claims > 0 && data.getClaimedChunks().size() >= claims
                    || kind.equals("load") && held != null && !held.isForceLoaded() && loads > 0 && data.getForceLoadedChunks().size() >= loads) {
                problem = "not_enough_power"; // the game's own numbers, which FtbClaims holds a player to
            } else {
                ClaimResult result = switch (kind) {
                    case "claim" -> data.claim(console, at, false);
                    case "unclaim" -> data.unclaim(console, at, false);
                    case "load" -> data.forceLoad(console, at, false);
                    default -> data.unForceLoad(console, at, false);
                };
                problem = result.isSuccess() ? null : result.getResultId();
                if (problem == null && kind.equals("claim") && manager.getChunk(at) instanceof ClaimedChunkImpl made) made.sendUpdateToAll();
            }
            if (problem == null) done++;
            else not.merge(problem, 1, Integer::sum);
        }
        int asked = chunks.size();
        StringBuilder line = new StringBuilder(switch (kind) {
            case "claim" -> "Claimed " + count(done, asked) + " for " + team.name() + ".";
            case "unclaim" -> team.name() + " gave up " + count(done, asked) + ".";
            case "load" -> team.name() + " now keeps " + count(done, asked) + " loaded.";
            default -> team.name() + " no longer keeps " + count(done, asked) + " loaded.";
        });
        not.forEach((problem, many) -> line.append(' ').append(many).append(": ").append(why(problem)).append('.'));
        return new AppOrders.Outcome(done > 0, line.toString());
    }

    private static String count(int done, int asked) {
        return (done == asked ? String.valueOf(done) : done + " of " + asked) + (asked == 1 ? " chunk" : " chunks");
    }

    /** Why FTB Chunks would not, in words: its own answers are keys for its own screen. */
    static String why(String problem) {
        problem = problem.substring(problem.lastIndexOf('.') + 1); // "ftbchunks.claim_result.not_enough_power"
        return switch (problem) {
            case "another_teams" -> "another team's";
            case "already_claimed" -> "claimed already";
            case "not_enough_power" -> "the team may have no more";
            case "dimension_forbidden" -> "nothing is claimed in this dimension";
            case "not_claimed" -> "not claimed";
            case "already_loaded" -> "kept loaded already";
            case "not_loaded" -> "not kept loaded";
            default -> problem.replace('_', ' ');
        };
    }
}

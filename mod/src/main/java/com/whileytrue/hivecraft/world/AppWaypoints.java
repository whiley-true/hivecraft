package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.net.WaypointsPayload;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The waypoints players set on the app's Map page, shown in their own games. The app's answer to every
 * heartbeat lists the world's waypoints ("waypoints": AppLink); each player online is told those that are
 * theirs to see, their own personal ones and their team's (theirs), whenever that list changes and when
 * they join, and their game puts them in its JourneyMap (WaypointsPayload, client/WaypointShower).
 *
 * A waypoint is set from above, on a map: it has no height. It is given the height of the ground there
 * where that part of the world is loaded when it is sent, and HEIGHT otherwise.
 */
public final class AppWaypoints {
    private static final int LOOK_EVERY = 40; // ticks between looks at what each player should be shown
    private static final int HEIGHT = 64;
    private static final int MOST = 300; // waypoints one player is told of

    private static final Map<UUID, String> told = new HashMap<>(); // what each player online was last told, without heights

    private AppWaypoints() {
    }

    /** @param all the app's list, or null: it gave none (an app from before it did), and nothing is told */
    static void tick(MinecraftServer server, JsonArray all) {
        if (all == null || server.getTickCount() % LOOK_EVERY != 0) return;
        TeamRoster roster = TeamRoster.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            JsonArray theirs = theirs(all, player.getGameProfile().getName(), roster.teamOf(player.getUUID()));
            String now = theirs.toString();
            if (now.equals(told.get(player.getUUID()))) continue;
            for (JsonElement each : theirs) each.getAsJsonObject().addProperty("y", height(server, each.getAsJsonObject()));
            String json = theirs.toString();
            if (json.length() > WaypointsPayload.LONGEST) continue;
            told.put(player.getUUID(), now);
            PacketDistributor.sendToPlayer(player, new WaypointsPayload(json));
        }
    }

    /** The waypoints of the app's list a player is to see: their own personal ones, and those of the team they are on.
     *  Each as their game is told it: name, rgb, dimension (as the game names it), x, z. */
    public static JsonArray theirs(JsonArray all, String name, int team) {
        JsonArray theirs = new JsonArray();
        for (JsonElement each : all) {
            if (theirs.size() >= MOST || !each.isJsonObject()) continue;
            JsonObject waypoint = each.getAsJsonObject();
            try {
                boolean own = "personal".equals(waypoint.get("scope").getAsString()) && name.toLowerCase(Locale.ROOT).equals(waypoint.get("owner").getAsString());
                boolean teams = "team".equals(waypoint.get("scope").getAsString()) && team > 0 && !waypoint.get("team").isJsonNull() && waypoint.get("team").getAsInt() == team;
                if (!own && !teams) continue;
                String dimension = waypoint.get("dimension").getAsString();
                JsonObject shown = new JsonObject();
                shown.addProperty("name", waypoint.get("name").getAsString());
                shown.addProperty("rgb", waypoint.get("rgb").getAsInt());
                shown.addProperty("dimension", dimension.contains(":") ? dimension : "minecraft:" + dimension); // the map's "overworld"
                shown.addProperty("x", waypoint.get("x").getAsInt());
                shown.addProperty("z", waypoint.get("z").getAsInt());
                theirs.add(shown);
            } catch (RuntimeException e) {
                // one the app wrote otherwise than this game reads: passed over
            }
        }
        return theirs;
    }

    private static int height(MinecraftServer server, JsonObject waypoint) {
        ResourceLocation dimension = ResourceLocation.tryParse(waypoint.get("dimension").getAsString());
        ServerLevel level = dimension == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        int x = waypoint.get("x").getAsInt(), z = waypoint.get("z").getAsInt();
        if (level == null || !level.hasChunk(x >> 4, z >> 4)) return HEIGHT;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        told.remove(event.getEntity().getUUID()); // told afresh the next time they join
    }

    static void stopped() {
        told.clear();
    }
}

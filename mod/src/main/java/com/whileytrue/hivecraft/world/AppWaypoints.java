package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.net.WaypointsPayload;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * theirs to see whenever that changes and when they join, and their game puts them in its JourneyMap
 * (WaypointsPayload, client/WaypointShower). A player sees their own personal ones, their team's, and the
 * global ones, which are everyone's (since mod 2.74.0), but none they have hidden on the Map page, by
 * itself or with its category ("hidden_for"): a hidden one is left out of what their game is told, so it
 * is on neither map nor in the world, and is told again when they are no longer listed.
 *
 * Since mod 2.74.0 a player is told two things more. Where players died ("deaths" in the answer), each to
 * the players the app lists for it ("show_to"), under its name or, for those who chose so, its name with
 * when it was ("stamped_for"): a waypoint like the rest, with the skull for its icon. JourneyMap makes no
 * death points of its own in this game (mixin/JourneyMapStateMixin), so each death has one mark. And the
 * waystones the player has hidden ("waystones_hidden"), whose waypoints, which the Waystones mod puts in
 * JourneyMap itself, their game then switches off.
 *
 * A waypoint is set from above, on a map: it has no height. It is given the height of the ground there
 * where that part of the world is loaded when it is sent, and HEIGHT otherwise. A death has its own.
 */
public final class AppWaypoints {
    private static final int LOOK_EVERY = 40; // ticks between looks at what each player should be shown
    private static final int HEIGHT = 64;
    private static final int MOST = 300; // waypoints one player is told of
    private static final int DEATH_RGB = 0xE5484D; // the app's red
    /** The icons a waypoint can have, as the app names them; any other is shown as a pin. */
    public static final Set<String> ICONS = Set.of("pin", "house", "mine", "skull", "star", "flag", "portal", "chest");

    private static final Map<UUID, String> told = new HashMap<>(); // what each player online was last told, without heights

    private AppWaypoints() {
    }

    /** @param all the app's list, or null: it gave none (an app from before it did), and nothing is told */
    static void tick(MinecraftServer server, JsonArray all, JsonArray deaths, JsonObject waystonesHidden) {
        if (all == null || server.getTickCount() % LOOK_EVERY != 0) return;
        TeamRoster roster = TeamRoster.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            JsonObject theirs = told(all, deaths, waystonesHidden, player.getGameProfile().getName(), roster.teamOf(player.getUUID()));
            String now = theirs.toString();
            if (now.equals(told.get(player.getUUID()))) continue;
            for (JsonElement each : theirs.getAsJsonArray("waypoints")) {
                if (!each.getAsJsonObject().has("y")) each.getAsJsonObject().addProperty("y", height(server, each.getAsJsonObject()));
            }
            String json = theirs.toString();
            if (json.length() > WaypointsPayload.LONGEST) continue;
            told.put(player.getUUID(), now);
            PacketDistributor.sendToPlayer(player, new WaypointsPayload(json));
        }
    }

    /**
     * Everything a player's game is told: "waypoints", theirs of the app's list and then the deaths shown
     * to them, and "waystones_hidden", the ids of the waystones they have hidden.
     */
    public static JsonObject told(JsonArray all, JsonArray deaths, JsonObject waystonesHidden, String name, int team) {
        String lower = name.toLowerCase(Locale.ROOT);
        JsonArray waypoints = theirs(all, name, team);
        if (deaths != null) {
            for (JsonElement each : deaths) {
                if (waypoints.size() >= MOST || !each.isJsonObject()) continue;
                JsonObject death = each.getAsJsonObject();
                try {
                    if (!names(death.get("show_to")).contains(lower)) continue;
                    String dimension = death.get("dimension").getAsString();
                    JsonObject shown = new JsonObject();
                    shown.addProperty("name", death.get(names(death.get("stamped_for")).contains(lower) ? "name_stamped" : "name").getAsString());
                    shown.addProperty("rgb", DEATH_RGB);
                    shown.addProperty("dimension", dimension.contains(":") ? dimension : "minecraft:" + dimension);
                    shown.addProperty("x", death.get("x").getAsInt());
                    shown.addProperty("y", death.get("y").getAsInt());
                    shown.addProperty("z", death.get("z").getAsInt());
                    shown.addProperty("icon", "skull");
                    shown.addProperty("category", "Deaths");
                    waypoints.add(shown);
                } catch (RuntimeException e) {
                    // one the app wrote otherwise than this game reads: passed over
                }
            }
        }
        JsonArray hidden = new JsonArray();
        JsonElement theirs = waystonesHidden == null ? null : waystonesHidden.get(lower);
        if (theirs != null && theirs.isJsonArray()) {
            for (JsonElement id : theirs.getAsJsonArray()) {
                if (id.isJsonPrimitive()) hidden.add(id.getAsString());
            }
        }
        JsonObject told = new JsonObject();
        told.add("waypoints", waypoints);
        told.add("waystones_hidden", hidden);
        return told;
    }

    /** The names in a list of the app's, as they are: it writes them in lower case. None where there is no list. */
    private static Set<String> names(JsonElement list) {
        Set<String> names = new HashSet<>();
        if (list != null && list.isJsonArray()) {
            for (JsonElement name : list.getAsJsonArray()) {
                if (name.isJsonPrimitive()) names.add(name.getAsString().toLowerCase(Locale.ROOT));
            }
        }
        return names;
    }

    /** The waypoints of the app's list a player is to see: their own personal ones, those of the team they are on and
     *  the global ones, less those they have hidden. Each as their game is told it: name, rgb, dimension (as the game
     *  names it), x, z, icon, and category where it is in one. */
    public static JsonArray theirs(JsonArray all, String name, int team) {
        String lower = name.toLowerCase(Locale.ROOT);
        JsonArray theirs = new JsonArray();
        for (JsonElement each : all) {
            if (theirs.size() >= MOST || !each.isJsonObject()) continue;
            JsonObject waypoint = each.getAsJsonObject();
            try {
                String scope = waypoint.get("scope").getAsString();
                boolean own = "personal".equals(scope) && lower.equals(waypoint.get("owner").getAsString());
                boolean teams = "team".equals(scope) && team > 0 && !waypoint.get("team").isJsonNull() && waypoint.get("team").getAsInt() == team;
                if (!own && !teams && !"global".equals(scope)) continue;
                if (names(waypoint.get("hidden_for")).contains(lower)) continue;
                String dimension = waypoint.get("dimension").getAsString();
                JsonObject shown = new JsonObject();
                shown.addProperty("name", waypoint.get("name").getAsString());
                shown.addProperty("rgb", waypoint.get("rgb").getAsInt());
                shown.addProperty("dimension", dimension.contains(":") ? dimension : "minecraft:" + dimension); // the map's "overworld"
                shown.addProperty("x", waypoint.get("x").getAsInt());
                shown.addProperty("z", waypoint.get("z").getAsInt());
                JsonElement icon = waypoint.get("icon");
                shown.addProperty("icon", icon != null && icon.isJsonPrimitive() && ICONS.contains(icon.getAsString()) ? icon.getAsString() : "pin");
                JsonElement category = waypoint.get("category");
                if (category != null && category.isJsonPrimitive() && !category.getAsString().isBlank()) shown.addProperty("category", category.getAsString());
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

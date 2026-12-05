package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.net.MapRequestPayload;
import com.whileytrue.hivecraft.net.MapTilePayload;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * The app is given each player's own map: the JourneyMap their own game has drawn of what they have seen. A
 * server has no such map, so it asks each player's game for theirs and passes it on.
 *
 * When ("map_pull" in the setup's system): "play", every map_pull_hours hours of the game running (an hour
 * is 72,000 ticks; time the game is held does not count); "real", every so many hours by the clock; "off",
 * never. The host can ask at once: /hivecraft map pull, or /hivecraft map pull all for every tile and not
 * only those that changed. Only the players online are asked: a player who is away is asked the next time.
 *
 * A player's map is also fetched when it is first drawn, without waiting for those hours: each player is
 * asked for the whole of theirs once, two minutes into their first time in the running game, which gives
 * JourneyMap time to draw and save where they stand. Their game answers once it has a tile to send, however
 * long that takes (client/MapSender). Who has been asked is kept in the world. Not where "map_pull" is off.
 *
 * Asked, a player's game sends the tiles of its JourneyMap that changed since it last sent any
 * (client/MapSender), each in pieces (MapTilePayload). The pieces are put together here, and a whole tile
 * is handed to the app with the pairing key (PUT /api/game/pairing/maps/{player}/{dimension}/{x}/{z}).
 * A game is held to what a map can be: a tile of 2 MB at most, pieces in order, and no more than PENDING
 * tiles half sent at once; anything else is dropped. A game without the mod's client half, or without
 * JourneyMap, sends nothing.
 */
public final class MapPull {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long TICKS_PER_HOUR = 72000;
    private static final long MILLIS_PER_HOUR = 3_600_000;
    private static final int LARGEST_TILE = 2 * 1024 * 1024;
    private static final int PENDING = 8;
    private static final int LOOK_EVERY = 200;
    private static final int FIRST_AFTER = 12; // looks a player is in the running game before their first map is asked for: two minutes

    /** @param clock whether the hours are the clock's, not the game's
     *  @param hours 0 = never */
    public record Rules(boolean clock, int hours) {
    }

    private record Tile(String dimension, int x, int z) {
    }

    private static final class Half {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int next;
    }

    private static final Rules NEVER = new Rules(false, 0);
    private static Rules rules = NEVER;
    private static final Map<UUID, Map<Tile, Half>> coming = new HashMap<>();
    private static final Map<UUID, Integer> waited = new HashMap<>(); // looks each player not yet asked for their first map has been in the running game

    private MapPull() {
    }

    public static void started(MinecraftServer server) {
        stopped();
        rules = read(HiveWorldData.get(server).setup());
    }

    public static void stopped() {
        rules = NEVER;
        coming.clear();
        waited.clear();
    }

    /** When a setup has the maps fetched; never, for a world with no setup or one that cannot be read. */
    public static Rules read(String setup) {
        try {
            JsonObject system = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("system");
            String how = system.has("map_pull") ? system.get("map_pull").getAsString() : "off";
            JsonElement hours = system.get("map_pull_hours");
            if (how.equals("off") || hours == null || !hours.isJsonPrimitive() || !hours.getAsJsonPrimitive().isNumber()) return NEVER;
            return new Rules(how.equals("real"), Math.max(1, hours.getAsInt()));
        } catch (RuntimeException e) {
            return NEVER;
        }
    }

    /** Whether it is time: so many hours since the last. Never before there has been a first time to count from. */
    public static boolean due(Rules rules, long last, long now) {
        if (rules.hours() <= 0 || last < 0) return false;
        return now - last >= rules.hours() * (rules.clock() ? MILLIS_PER_HOUR : TICKS_PER_HOUR);
    }

    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (rules.hours() <= 0 || server.getTickCount() % LOOK_EVERY != 0 || !WorldStart.running()) return;
        HiveWorldData data = HiveWorldData.get(server);
        long gameTime = server.overworld().getGameTime(), millis = System.currentTimeMillis();
        long last = data.mapPulledAt(rules.clock());
        if (last < 0) data.setMapPulled(gameTime, millis); // the hours are counted from the first time the game runs
        else if (due(rules, last, rules.clock() ? millis : gameTime)) ask(server, false);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (data.mapAsked(player.getUUID()) || !first(waited.merge(player.getUUID(), 1, Integer::sum))) continue;
            waited.remove(player.getUUID());
            data.setMapAsked(player.getUUID());
            PacketDistributor.sendToPlayer(player, new MapRequestPayload(true));
            LOGGER.info("HiveCraft: asked {} for their map, for the first time", player.getGameProfile().getName());
        }
    }

    /** Whether a player who has been in the running game for this many looks is asked for their first map. */
    public static boolean first(int looks) {
        return looks >= FIRST_AFTER;
    }

    /** Asks every player online for their map. */
    public static int ask(MinecraftServer server, boolean everything) {
        HiveWorldData.get(server).setMapPulled(server.overworld().getGameTime(), System.currentTimeMillis());
        int asked = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, new MapRequestPayload(everything));
            asked++;
        }
        LOGGER.info("HiveCraft: asked {} players for their maps", asked);
        return asked;
    }

    /** A piece of a tile from a player's game. A whole tile is handed to the app. */
    public static void piece(ServerPlayer player, MapTilePayload piece) {
        byte[] whole = add(player.getUUID(), piece);
        if (whole == null) return;
        WorldStart.upload("/api/game/pairing/maps/" + player.getGameProfile().getName() + "/" + piece.dimension() + "/" + piece.x() + "/" + piece.z(), whole, "image/png");
    }

    /** Puts a piece with the ones before it. The whole tile once its last piece is in; null until then, and for a piece that does not fit. */
    public static byte[] add(UUID player, MapTilePayload piece) {
        if (!piece.dimension().matches("[a-z0-9_]{1,40}") || piece.parts() < 1 || piece.parts() > LARGEST_TILE / MapTilePayload.PIECE + 1
                || piece.part() < 0 || piece.part() >= piece.parts() || piece.bytes().length > MapTilePayload.PIECE) return null;
        Map<Tile, Half> theirs = coming.computeIfAbsent(player, id -> new HashMap<>());
        Tile tile = new Tile(piece.dimension(), piece.x(), piece.z());
        if (piece.part() == 0) {
            theirs.remove(tile);
            if (theirs.size() >= PENDING) return null;
            theirs.put(tile, new Half());
        }
        Half half = theirs.get(tile);
        if (half == null || half.next != piece.part()) { // out of order, or a piece of a tile never begun
            theirs.remove(tile);
            return null;
        }
        half.bytes.writeBytes(piece.bytes());
        half.next++;
        if (half.next < piece.parts()) return null;
        theirs.remove(tile);
        return half.bytes.toByteArray();
    }

    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        coming.remove(event.getEntity().getUUID());
        waited.remove(event.getEntity().getUUID());
    }

    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft").then(Commands.literal("map").requires(WorldStart::host)
                .then(Commands.literal("pull")
                        .executes(context -> {
                            int asked = ask(context.getSource().getServer(), false);
                            context.getSource().sendSuccess(() -> Component.translatable("hivecraft.map.asked", asked), false);
                            return asked;
                        })
                        .then(Commands.literal("all").executes(context -> {
                            int asked = ask(context.getSource().getServer(), true);
                            context.getSource().sendSuccess(() -> Component.translatable("hivecraft.map.asked", asked), false);
                            return asked;
                        })))));
    }
}

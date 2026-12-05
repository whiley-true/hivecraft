package com.whileytrue.hivecraft.client;

import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.net.MapRequestPayload;
import com.whileytrue.hivecraft.net.MapTilePayload;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * A player's game sends the server its map when asked (world/MapPull): the tiles JourneyMap has drawn for
 * the world being played, read from JourneyMap's own folder for it (journeymap/data/mp/[world]/overworld/day,
 * a PNG picture 512 blocks square to a tile, named x,z.png). Only the day map of the overworld is sent.
 *
 * The tiles changed since this game last sent any are sent, or all of them when the server asks for
 * everything; when that was is kept beside the tiles, in a file of its own (hivecraft-sent). A tile goes in
 * pieces, a few each tick, so a large map does not hold the game up or swamp the server. Nothing is sent
 * without JourneyMap, which is asked for its folder by name: it is not compiled against.
 *
 * A game asked before JourneyMap has saved its first tile has nothing to send yet: it looks again every ten
 * seconds, for up to half an hour, and answers once there is one. That is how a new player's map reaches
 * the app when it is first drawn.
 */
public final class MapSender {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern TILE = Pattern.compile("(-?\\d+),(-?\\d+)\\.png");
    private static final String DIMENSION = "overworld";
    private static final String SENT = "hivecraft-sent";
    private static final int PIECES_A_TICK = 2;
    private static final long LARGEST_TILE = 2L * 1024 * 1024;

    private static final int LOOK_AGAIN = 200; // ticks between looks for a map that is not drawn yet
    private static final int LOOKS = 180; // how often it is looked for before the request is let go: half an hour

    private static final Queue<MapTilePayload> waiting = new ArrayDeque<>();
    private static MapRequestPayload unanswered; // asked for while there was no tile yet
    private static int looked, untilLook;

    private MapSender() {
    }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            waiting.clear();
            unanswered = null;
            MapRequestPayload.take();
            return;
        }
        MapRequestPayload asked = MapRequestPayload.take();
        if (asked != null && ModList.get().isLoaded("journeymap")) {
            unanswered = gather(minecraft, asked.everything()) ? null : asked;
            looked = 0;
            untilLook = LOOK_AGAIN;
        } else if (unanswered != null && --untilLook <= 0) {
            untilLook = LOOK_AGAIN;
            if (gather(minecraft, unanswered.everything()) || ++looked >= LOOKS) unanswered = null;
        }
        for (int sent = 0; sent < PIECES_A_TICK && !waiting.isEmpty(); sent++) PacketDistributor.sendToServer(waiting.poll());
    }

    /** JourneyMap's folder for the world being played, or null. */
    private static File worldFolder(Minecraft minecraft) {
        try {
            return (File) Class.forName("journeymap.client.io.FileHandler").getMethod("getJMWorldDir", Minecraft.class).invoke(null, minecraft);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            LOGGER.warn("HiveCraft could not ask JourneyMap where its map is, so none is sent", e);
            return null;
        }
    }

    /** Queues the tiles to send. False when JourneyMap has drawn none yet: there is nothing to answer with. */
    private static boolean gather(Minecraft minecraft, boolean everything) {
        File world = worldFolder(minecraft);
        if (world == null) return true; // JourneyMap cannot be asked: looking again would not help
        Path tiles = world.toPath().resolve(DIMENSION).resolve("day"), marker = world.toPath().resolve(SENT);
        File[] files = tiles.toFile().listFiles();
        if (files == null || Arrays.stream(files).noneMatch(file -> TILE.matcher(file.getName()).matches() && file.length() > 0)) return false;
        try {
            long since = everything || !Files.isRegularFile(marker) ? Long.MIN_VALUE : Files.getLastModifiedTime(marker).toMillis();
            long now = System.currentTimeMillis();
            int count = 0;
            for (File file : files) {
                Matcher name = TILE.matcher(file.getName());
                if (!name.matches() || file.lastModified() <= since || file.length() > LARGEST_TILE || file.length() == 0) continue;
                waiting.addAll(Arrays.asList(pieces(DIMENSION, Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2)), Files.readAllBytes(file.toPath()))));
                count++;
            }
            if (!Files.isRegularFile(marker)) Files.createFile(marker);
            Files.setLastModifiedTime(marker, FileTime.fromMillis(now));
            LOGGER.info("HiveCraft: sending {} tiles of the map to the server", count);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not read JourneyMap's map, so it is not sent", e);
        }
        return true;
    }

    /** Cuts a tile into the pieces it is sent in. */
    public static MapTilePayload[] pieces(String dimension, int x, int z, byte[] png) {
        int parts = Math.max(1, (png.length + MapTilePayload.PIECE - 1) / MapTilePayload.PIECE);
        MapTilePayload[] pieces = new MapTilePayload[parts];
        for (int part = 0; part < parts; part++) {
            pieces[part] = new MapTilePayload(dimension, x, z, part, parts,
                    Arrays.copyOfRange(png, part * MapTilePayload.PIECE, Math.min(png.length, (part + 1) * MapTilePayload.PIECE)));
        }
        return pieces;
    }
}

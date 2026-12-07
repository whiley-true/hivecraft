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
 * a PNG picture 512 blocks square to a tile, named x,z.png). The overworld is sent, in two kinds: the day
 * map, and the topography map JourneyMap draws beside it (the folder topo; since 2.67.0).
 *
 * JourneyMap has a switch of its own for drawing the topography map (Map Topography, in its Cartography
 * settings). It is kept on (keepTopography): a player who turns it off finds it on again within two
 * seconds, so every player's map has its topography, and a team's map has it from all of its players.
 *
 * The tiles changed since this game last sent any are sent, or all of them when the server asks for
 * everything; when that was is kept beside the tiles, in a file of its own for each kind (hivecraft-sent
 * for the day map, hivecraft-sent-topo for the topography map, so a game that sent its day map before
 * 2.67.0 sends the whole of its topography map the first time it is asked). A tile goes in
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
    private static final String[] KINDS = {"day", "topo"}; // JourneyMap's folders for the maps sent
    private static final String SENT = "hivecraft-sent";
    private static final int KEEP_EVERY = 40; // ticks between looks at JourneyMap's topography switch
    private static final int PIECES_A_TICK = 2;
    private static final long LARGEST_TILE = 2L * 1024 * 1024;

    private static final int LOOK_AGAIN = 200; // ticks between looks for a map that is not drawn yet
    private static final int LOOKS = 180; // how often it is looked for before the request is let go: half an hour

    private static final Queue<MapTilePayload> waiting = new ArrayDeque<>();
    private static MapRequestPayload unanswered; // asked for while there was no tile yet
    private static int looked, untilLook, untilKept;
    private static boolean cannotKeep; // JourneyMap's switch could not be reached: said once, and not tried again

    private MapSender() {
    }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (--untilKept <= 0) {
            untilKept = KEEP_EVERY;
            if (!cannotKeep && ModList.get().isLoaded("journeymap")) keepTopography();
        }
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

    /** Switches JourneyMap's Map Topography on where it is off. It is asked by name: it is not compiled against. */
    private static void keepTopography() {
        try {
            Object client = Class.forName("journeymap.client.JourneymapClient").getMethod("getInstance").invoke(null);
            Object core = client == null ? null : client.getClass().getMethod("getCoreProperties").invoke(client);
            if (core == null) return; // JourneyMap has not read its settings yet
            Object field = core.getClass().getField("mapTopography").get(core);
            if (Boolean.TRUE.equals(field.getClass().getMethod("get").invoke(field))) return;
            field.getClass().getMethod("set", Boolean.class).invoke(field, Boolean.TRUE);
            LOGGER.info("HiveCraft: JourneyMap's topography map was switched off, and is on again");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            cannotKeep = true;
            LOGGER.warn("HiveCraft could not keep JourneyMap's topography map on, so a player may turn it off", e);
        }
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

    /** Queues the tiles to send, of each kind. False when JourneyMap has drawn none of the day map yet:
     *  there is nothing to answer with. */
    private static boolean gather(Minecraft minecraft, boolean everything) {
        File world = worldFolder(minecraft);
        if (world == null) return true; // JourneyMap cannot be asked: looking again would not help
        File[] day = world.toPath().resolve(DIMENSION).resolve(KINDS[0]).toFile().listFiles();
        if (day == null || Arrays.stream(day).noneMatch(file -> TILE.matcher(file.getName()).matches() && file.length() > 0)) return false;
        for (String kind : KINDS) {
            // when a kind was last sent is kept by kind: the day map's in the file it always was
            Path marker = world.toPath().resolve(kind.equals(KINDS[0]) ? SENT : SENT + "-" + kind);
            File[] files = world.toPath().resolve(DIMENSION).resolve(kind).toFile().listFiles();
            if (files == null) continue; // none of this kind is drawn yet: it is all sent once there is
            try {
                long since = everything || !Files.isRegularFile(marker) ? Long.MIN_VALUE : Files.getLastModifiedTime(marker).toMillis();
                long now = System.currentTimeMillis();
                int count = 0;
                for (File file : files) {
                    Matcher name = TILE.matcher(file.getName());
                    if (!name.matches() || file.lastModified() <= since || file.length() > LARGEST_TILE || file.length() == 0) continue;
                    waiting.addAll(Arrays.asList(pieces(DIMENSION, kind, Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2)), Files.readAllBytes(file.toPath()))));
                    count++;
                }
                if (!Files.isRegularFile(marker)) Files.createFile(marker);
                Files.setLastModifiedTime(marker, FileTime.fromMillis(now));
                LOGGER.info("HiveCraft: sending {} tiles of the {} map to the server", count, kind);
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("HiveCraft could not read JourneyMap's {} map, so it is not sent", kind, e);
            }
        }
        return true;
    }

    /** Cuts a tile into the pieces it is sent in. */
    public static MapTilePayload[] pieces(String dimension, String kind, int x, int z, byte[] png) {
        int parts = Math.max(1, (png.length + MapTilePayload.PIECE - 1) / MapTilePayload.PIECE);
        MapTilePayload[] pieces = new MapTilePayload[parts];
        for (int part = 0; part < parts; part++) {
            pieces[part] = new MapTilePayload(dimension, kind, x, z, part, parts,
                    Arrays.copyOfRange(png, part * MapTilePayload.PIECE, Math.min(png.length, (part + 1) * MapTilePayload.PIECE)));
        }
        return pieces;
    }
}

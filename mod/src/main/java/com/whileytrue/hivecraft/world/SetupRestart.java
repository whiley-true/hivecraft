package com.whileytrue.hivecraft.world;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * A world restarts by itself to take a setup changed in the HiveCraft app, where the host has said so there
 * (App config's "Restart on setup change"; the app's answer to a heartbeat carries it, AppLink.restart).
 * Without that the game is held until the host restarts the world by hand, as it always was (WorldStart).
 *
 * A setup that was changed holds the game already, so nothing is lost by restarting but the players'
 * connections. They are warned in chat, WARNING seconds ahead and again as it nears; then every player but
 * the host is sent off with a line saying why, and the world stops and starts again, which is when it takes
 * the app's setup (SetupSync). The players join again.
 *
 *   a server that runs on its own   leaves the file MARKER in its folder and stops. cli.py's server command,
 *                                   which started it, sees the file and starts it again. A server started
 *                                   any other way would stay stopped, so this is only done where the
 *                                   environment says who started it (ENV); elsewhere the game stays held
 *   a world hosted from a PC        the host's own game leaves the world and opens it again (the client's
 *                                   half sets `reopen`); it is opened to the other players again as it
 *                                   always is (HiveCraftClient.openToPlayers)
 *
 * A world restarts once for a setup: if it comes back still running the setup it had (the app did not
 * answer as it started), it stays held and waits for the host, and does not stop again and again. The
 * settings a running world is handed as they change (LiveSettings) never come here: they need no restart.
 */
public final class SetupRestart {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** The file a server leaves in its folder to be started again. tools/server.py knows the name. */
    public static final String MARKER = "hivecraft-restart";
    /** Set by whatever started a server and will start it again when it stops with MARKER left. */
    public static final String ENV = "HIVECRAFT_RESTARTS";
    public static final int WARNING = 30; // seconds
    private static final int TICKS_A_SECOND = 20;
    private static final List<Integer> SAID_AT = List.of(30, 10, 5, 4, 3, 2, 1); // seconds left at which the players are told

    /** Leaves and reopens the world of this folder name: set by the client's half, null on a server that runs on its own. */
    public static volatile Consumer<String> reopen;

    private static int left = -1; // ticks until the restart; -1 = none is counted down
    private static boolean done; // the restart is under way: nothing more is counted

    private SetupRestart() {
    }

    static void stopped() {
        left = -1;
        done = false;
    }

    /** Whether the players are told with this many ticks left. */
    public static boolean said(int ticks) {
        return ticks % TICKS_A_SECOND == 0 && SAID_AT.contains(ticks / TICKS_A_SECOND);
    }

    /** Whether a world may restart for the setup it runs: not when it restarted for that very setup already. */
    public static boolean once(String stamp, String restartedFor) {
        return stamp.isBlank() || !stamp.equals(restartedFor);
    }

    /** Whether this server can be started again once it has stopped. */
    private static boolean able(MinecraftServer server) {
        return server.isDedicatedServer() ? System.getenv(ENV) != null : reopen != null;
    }

    /**
     * Every tick of a world that has a link to the app (WorldStart).
     *
     * @param wanted whether the app says the world is to restart: its setup was changed, and the host has
     *               restarts on
     * @param current whether the app says the world runs the setup submitted in it
     */
    static void tick(MinecraftServer server, boolean wanted, boolean current) {
        if (done) return;
        HiveWorldData data = HiveWorldData.get(server);
        if (current && !data.restartedFor().isEmpty()) data.setRestartedFor(""); // the setup was taken: the next change restarts again
        if (!wanted || !able(server) || !once(data.setupStamp(), data.restartedFor())) {
            if (left >= 0) {
                left = -1;
                server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.restart.off"), false);
            }
            return;
        }
        if (left < 0) {
            left = WARNING * TICKS_A_SECOND;
            LOGGER.info("HiveCraft: the setup was changed in the app, so the world restarts in {} seconds to take it", WARNING);
        }
        if (said(left)) server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.restart.warn", left / TICKS_A_SECOND), false);
        if (left-- > 0) return;
        done = true;
        data.setRestartedFor(data.setupStamp());
        restart(server);
    }

    private static void restart(MinecraftServer server) {
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (!server.isSingleplayerOwner(player.getGameProfile())) player.connection.disconnect(Component.translatable("hivecraft.restart.kick"));
        }
        if (server.isDedicatedServer()) {
            try {
                Files.writeString(server.getServerDirectory().resolve(MARKER), "restart");
            } catch (IOException e) {
                LOGGER.warn("HiveCraft could not ask to be started again, so the server stays up and held", e);
                return;
            }
            LOGGER.info("HiveCraft: stopping to take the setup changed in the app; the server is started again by what started it");
            server.halt(false);
            return;
        }
        Consumer<String> open = reopen;
        if (open == null) return;
        String folder = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
        LOGGER.info("HiveCraft: leaving the world {} and opening it again, to take the setup changed in the app", folder);
        open.accept(folder);
    }
}

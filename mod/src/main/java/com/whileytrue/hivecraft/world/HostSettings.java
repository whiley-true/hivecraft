package com.whileytrue.hivecraft.world;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * What the host chose on the Host Game screen that the game's own world settings have no place for. The
 * screen leaves it here just before the world is created; when that world's server starts, it is written
 * into the world (HiveWorldData) and forgotten here.
 *
 * @param folder             the save folder the world is being created in, so the choices never land in
 *                           another world that happens to be opened next
 * @param starvingKills      false = hunger stops at half a heart whatever the difficulty
 * @param insomniaDays       days without sleep before phantoms may come; 0 = never (the doInsomnia game
 *                           rule is off as well)
 * @param simulationDistance the world's simulation distance, fixed from here on
 * @param app                where the HiveCraft app answers
 * @param appKey             the app's pairing key; blank = the world starts unpaired, and held
 * @param setup              the whole setup as JSON, as the summary shows it: teams, commands, win
 *                           conditions and the rest, for the parts of HiveCraft that will act on them
 * @param files              files to copy into the world, by their place in its folder: the teams' flags
 *                           and anthems
 */
public record HostSettings(String folder, boolean starvingKills, int insomniaDays, int simulationDistance, String app, String appKey,
                           String setup, Map<String, Path> files) {
    public static final int DEFAULT_VOTE_PERCENT = 51;
    public static final int DEFAULT_INSOMNIA_DAYS = 5;
    public static final int DEFAULT_SLEEPING_PERCENT = 50;
    /** The game's own number of days: fewer cannot be asked for, the game will not send phantoms sooner. */
    public static final int VANILLA_INSOMNIA_DAYS = 3;
    /** Where the app answers on the host's own computer: the address until the host says otherwise. */
    public static final String DEFAULT_APP = "http://127.0.0.1:8200";

    /** The port a game is open to other players on until the host says otherwise: the game's own. */
    public static final int DEFAULT_PORT = 25565;
    /** The ports a game can be opened on: the game takes none below. */
    public static final int LOWEST_PORT = 1024;
    public static final int HIGHEST_PORT = 65535;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static HostSettings pending;

    public static void setPending(HostSettings settings) {
        pending = settings;
    }

    /** Called when a server has started: writes the waiting choices into its world, if they are for it. */
    public static void applyTo(MinecraftServer server) {
        HostSettings settings = pending;
        pending = null;
        if (settings == null) return;
        Path world = server.getWorldPath(LevelResource.ROOT).normalize();
        if (!world.getFileName().toString().equals(settings.folder())) return;

        HiveWorldData.get(server).set(settings);
        // the difficulty chosen at setup is the world's for good: Peaceful is not on offer there, and the
        // game's own options would otherwise let the host switch to it afterwards
        server.setDifficultyLocked(true);

        settings.files().forEach((place, from) -> {
            try {
                Path to = world.resolve(place);
                Files.createDirectories(to.getParent());
                Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.warn("HiveCraft could not copy {} into the world as {}", from, place, e);
            }
        });
    }
}

package com.whileytrue.hivecraft.world;

import com.mojang.logging.LogUtils;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Making the world around spawn before anyone plays, out to the radius the host set on the System page.
 * Chunky, a mod of the pack, does the work; this starts it and hears when it is done.
 *
 * Chunky is reached by name, not compiled against, so the mod builds and runs without it. Without it there
 * is no pregeneration, and the world counts as made.
 */
final class Pregeneration {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String WORLD = "minecraft:overworld"; // Chunky names a world by its dimension
    private static final String API = "org.popcraft.chunky.api.ChunkyAPI";

    private Pregeneration() {
    }

    /**
     * Starts the pregeneration, or carries on with one a server before this one began. To be called once
     * the server has been running a moment: Chunky is not ready before then.
     *
     * @param radius      blocks around the world's spawn, a square
     * @param begunBefore whether an earlier server began it, so there may be a task of Chunky's to resume
     * @param progress    told how far it is, in whole percent, as it goes; on Chunky's thread
     * @param complete    run on the server's thread when it is done
     * @return false if it could not be started: Chunky is not there, or would not take the task
     */
    static boolean begin(MinecraftServer server, int radius, boolean begunBefore, IntConsumer progress, Runnable complete) {
        if (!ModList.get().isLoaded("chunky")) {
            LOGGER.warn("HiveCraft: Chunky is not installed, so the world is not pregenerated");
            return false;
        }
        try {
            Object chunky = Class.forName("org.popcraft.chunky.ChunkyProvider").getMethod("get").invoke(null);
            Object api = chunky.getClass().getMethod("getApi").invoke(chunky);
            Class<?> type = Class.forName(API);
            type.getMethod("onGenerationProgress", Consumer.class).invoke(api, (Consumer<Object>) event -> {
                if (WORLD.equals(read(event, "world"))) progress.accept(Pregeneration.<Float>read(event, "progress").intValue());
            });
            type.getMethod("onGenerationComplete", Consumer.class).invoke(api, (Consumer<Object>) event -> {
                if (WORLD.equals(read(event, "world"))) server.execute(complete);
            });

            if ((boolean) type.getMethod("isRunning", String.class).invoke(api, WORLD)) return true;
            if (begunBefore && (boolean) type.getMethod("continueTask", String.class).invoke(api, WORLD)) {
                LOGGER.info("HiveCraft: carrying on with the pregeneration");
                return true;
            }
            BlockPos spawn = server.overworld().getSharedSpawnPos();
            boolean started = (boolean) type.getMethod("startTask", String.class, String.class, double.class, double.class, double.class, double.class, String.class)
                    .invoke(api, WORLD, "square", (double) spawn.getX(), (double) spawn.getZ(), (double) radius, (double) radius, "region");
            if (started) LOGGER.info("HiveCraft: pregenerating {} blocks around spawn {}, {}", radius, spawn.getX(), spawn.getZ());
            else LOGGER.warn("HiveCraft: Chunky would not start the pregeneration");
            return started;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not start the pregeneration with Chunky", e);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T read(Object event, String part) {
        try {
            return (T) event.getClass().getMethod(part).invoke(event);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}

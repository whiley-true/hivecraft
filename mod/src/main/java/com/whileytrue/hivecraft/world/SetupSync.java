package com.whileytrue.hivecraft.world;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.slf4j.Logger;

/**
 * A world takes its setup from the HiveCraft app each time it starts. The host changes a game's settings in
 * the app and nowhere else; a world that is running goes on with the setup it started with, and the app
 * tells it, with the answer to its heartbeat, when another has been submitted since (AppLink: the game is
 * then held, SETUP_CHANGED). Restarting the world is what takes the new setup, here, before anything reads
 * it.
 *
 * The app gives a stamp with the setup, a short word that changes when anything in it does that a world has
 * to be restarted for. The world keeps the stamp of the setup it took and sends it with every heartbeat.
 * The settings the host may change while the world runs are no part of the stamp: the app hands a running
 * world each change (LiveSettings), and one made while the world was down is in the setup taken here, so a
 * setup that differs from the world's is taken whether its stamp is new or not.
 *
 * Nothing is taken where the world has no pairing key, the app does not answer within a few seconds or
 * does not take the key, or no setup is submitted in it: the world starts with what it has, and the
 * heartbeat holds it if that is not right. The test server asks nothing.
 */
public final class SetupSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PATIENCE_SECONDS = 5;

    private SetupSync() {
    }

    public static void applyTo(MinecraftServer server) {
        if (server instanceof GameTestServer) return;
        HiveWorldData data = HiveWorldData.get(server);
        if (data.appKey().isBlank()) return;
        AppLink.Loaded loaded;
        try {
            loaded = AppLink.setup(data.app(), data.appKey()).get(PATIENCE_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("HiveCraft: the app did not answer when asked for the setup, so the world starts with the one it has");
            return;
        }
        if (take(server, data, loaded.setup(), loaded.stamp())) {
            LOGGER.info("HiveCraft: this world has taken the setup submitted in the app");
        }
    }

    /** Takes a setup and its stamp as the app gave them. True when the world's setup was replaced; false
     *  when there was nothing to take, or the world had it already (its stamp is then kept all the same). */
    public static boolean take(MinecraftServer server, HiveWorldData data, JsonObject setup, String stamp) {
        if (setup == null || stamp == null || stamp.isBlank()) return false;
        boolean same = setup.equals(parsed(data.setup()));
        if (!same) {
            JsonObject world = child(setup, "world");
            int insomniaDays = number(world, "insomnia_days", 0); // "never" is 0
            if (insomniaDays > 0) insomniaDays = Math.max(HostSettings.VANILLA_INSOMNIA_DAYS, insomniaDays);
            boolean starvingKills = !world.has("starving_to_death") || world.get("starving_to_death").getAsBoolean();
            String taken = new GsonBuilder().setPrettyPrinting().create().toJson(setup);
            if (!data.setup().isBlank()) Teams.keep(Teams.newlyKept(data.setup(), taken)); // a place added for a player who is in the game already
            data.takeSetup(taken, starvingKills, HostSettings.afkStarves(world), HostSettings.afkSeconds(setup), insomniaDays,
                    number(child(setup, "system"), "simulation_distance", 0));
            GameRules rules = server.getGameRules();
            rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(number(world, "sleeping_percentage", HostSettings.DEFAULT_SLEEPING_PERCENT), server);
            rules.getRule(GameRules.RULE_DOINSOMNIA).set(insomniaDays > 0, server);
        }
        if (!stamp.equals(data.setupStamp())) data.setSetupStamp(stamp);
        return !same;
    }

    private static JsonObject parsed(String setup) {
        try {
            return setup.isBlank() ? null : JsonParser.parseString(setup).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JsonObject child(JsonObject from, String name) {
        return from.has(name) && from.get(name).isJsonObject() ? from.getAsJsonObject(name) : new JsonObject();
    }

    /** A number, or the fallback where there is none or a word stands in its place ("never", "off"). */
    private static int number(JsonObject from, String name, int fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }
}

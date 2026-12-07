package com.whileytrue.hivecraft.world;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * A server that runs on its own has no Host Game screen, so its setup comes from the HiveCraft app: the
 * host makes it on the app's Set up game page, and cli.py server-setup leaves it in the server's folder as
 * hivecraft-server.json, with the pairing key and where the app answers:
 *
 *   { "app": "http://127.0.0.1:8200", "key": "ABCD-EFGH-JKMN-PQRS", "setup": { ... } }
 *
 * When the server has started, a world with no setup of its own takes the file's, as a world created on
 * the Host Game screen takes that screen's (HostSettings), and a world with no pairing key takes the file's
 * key. A world that has either keeps its own: the file never changes a game that is under way. What the
 * world is made from before any of this is read (its seed, and the port, difficulty and number of players)
 * cli.py writes into server.properties from the same setup.
 */
public final class ServerSetup {
    public static final String FILE = "hivecraft-server.json";
    private static final Logger LOGGER = LogUtils.getLogger();

    private ServerSetup() {
    }

    public static void applyTo(MinecraftServer server) {
        if (!server.isDedicatedServer()) return;
        Path file = FMLPaths.GAMEDIR.get().resolve(FILE);
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            HiveWorldData data = HiveWorldData.get(server);
            String app = text(json, "app");
            String key = text(json, "key");
            JsonElement setup = json.get("setup");
            if (data.setup().isEmpty() && setup != null && setup.isJsonObject()) {
                JsonObject world = child(setup.getAsJsonObject(), "world");
                JsonObject system = child(setup.getAsJsonObject(), "system");
                boolean starvingKills = !world.has("starving_to_death") || world.get("starving_to_death").getAsBoolean();
                int insomniaDays = number(world, "insomnia_days", 0); // "never" is 0
                if (insomniaDays > 0) insomniaDays = Math.max(HostSettings.VANILLA_INSOMNIA_DAYS, insomniaDays);
                data.set(new HostSettings("", starvingKills, HostSettings.afkStarves(world), HostSettings.afkSeconds(setup.getAsJsonObject()), insomniaDays, number(system, "simulation_distance", 0),
                        app.isBlank() ? data.app() : app, key.isBlank() ? data.appKey() : key,
                        new GsonBuilder().setPrettyPrinting().create().toJson(setup), Map.of()));
                GameRules rules = server.getGameRules();
                rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(number(world, "sleeping_percentage", HostSettings.DEFAULT_SLEEPING_PERCENT), server);
                rules.getRule(GameRules.RULE_DOINSOMNIA).set(insomniaDays > 0, server);
                server.setDifficultyLocked(true); // as a world from the Host Game screen: the difficulty is the world's for good
                LOGGER.info("HiveCraft: this world had no setup, and has taken the one in {}", FILE);
            } else if (data.appKey().isBlank() && !key.isBlank()) {
                if (!app.isBlank()) data.setApp(app);
                data.setAppKey(key);
                LOGGER.info("HiveCraft: this world had no pairing key, and has taken the one in {}", FILE);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not read {}, so nothing was taken from it", FILE, e);
        }
    }

    private static String text(JsonObject from, String name) {
        return from.has(name) && from.get(name).isJsonPrimitive() ? from.get(name).getAsString().trim() : "";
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

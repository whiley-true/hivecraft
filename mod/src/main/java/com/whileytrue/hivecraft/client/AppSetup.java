package com.whileytrue.hivecraft.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.world.HostSettings;
import com.whileytrue.hivecraft.world.SystemSettings;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;

/**
 * A game's setup as the host saved it on the HiveCraft app's Set up game page, which is the only place a
 * game is set up. The Host Game screen asks the app for it (AppLink.setup) and creates the world from it;
 * a server that runs on its own is handed the same JSON in a file (ServerSetup).
 *
 * The world keeps the whole JSON as it came. Only what the game itself has to be told before or as the world
 * is made is read out of it here.
 *
 * @param name               the world's name; blank where the setup has none
 * @param seed               blank = a random one
 * @param afkStarves         whether a player who is away from their keyboard goes on getting hungry
 * @param afkSeconds         the Global AFK Detection Time, in seconds
 * @param insomniaDays       days without sleep before phantoms may come; 0 = never
 * @param port               the port other players join on
 * @param whitelist          the players who may join, where whitelistOn
 * @param json               the whole setup, as the world keeps it
 */
record AppSetup(String name, Difficulty difficulty, String seed, boolean starvingKills, boolean afkStarves, int afkSeconds, int insomniaDays, int sleepingPercent,
                int viewDistance, int simulationDistance, int port, boolean whitelistOn, List<String> whitelist, String json) {

    static AppSetup read(JsonObject setup) {
        JsonObject world = child(setup, "world");
        JsonObject system = child(setup, "system");
        JsonObject teams = child(setup, "teams");

        Difficulty difficulty = Difficulty.byName(text(world, "difficulty"));
        if (difficulty == null || difficulty == Difficulty.PEACEFUL) difficulty = Difficulty.NORMAL;
        String seed = text(world, "seed");
        int insomnia = number(world, "insomnia_days", 0); // "never" is 0
        if (insomnia > 0) insomnia = Math.max(HostSettings.VANILLA_INSOMNIA_DAYS, insomnia);
        int port = number(child(setup, "network"), "port", HostSettings.DEFAULT_PORT);
        if (port < HostSettings.LOWEST_PORT || port > HostSettings.HIGHEST_PORT) port = HostSettings.DEFAULT_PORT;

        List<String> whitelist = new ArrayList<>();
        JsonElement named = teams.get("whitelisted");
        if (named != null && named.isJsonArray()) named.getAsJsonArray().forEach(name -> whitelist.add(name.getAsString()));

        return new AppSetup(text(world, "world_name"), difficulty, seed.equals("random") ? "" : seed,
                !world.has("starving_to_death") || world.get("starving_to_death").getAsBoolean(), HostSettings.afkStarves(world), HostSettings.afkSeconds(setup), insomnia,
                Mth.clamp(number(world, "sleeping_percentage", HostSettings.DEFAULT_SLEEPING_PERCENT), 1, 100),
                SystemSettings.VIEW.nearest(number(system, "view_distance", SystemSettings.VIEW.start())),
                SystemSettings.SIMULATION.nearest(number(system, "simulation_distance", SystemSettings.SIMULATION.start())),
                port, teams.has("whitelist") && teams.get("whitelist").getAsBoolean(), List.copyOf(whitelist),
                new GsonBuilder().setPrettyPrinting().create().toJson(setup));
    }

    private static JsonObject child(JsonObject from, String name) {
        return from.has(name) && from.get(name).isJsonObject() ? from.getAsJsonObject(name) : new JsonObject();
    }

    private static String text(JsonObject from, String name) {
        return from.has(name) && from.get(name).isJsonPrimitive() ? from.get(name).getAsString().trim() : "";
    }

    /** A number, or the fallback where there is none or a word stands in its place ("never", "off"). */
    private static int number(JsonObject from, String name, int fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }
}

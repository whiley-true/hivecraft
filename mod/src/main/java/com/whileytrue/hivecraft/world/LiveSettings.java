package com.whileytrue.hivecraft.world;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

/**
 * The System settings of a world that is running (SystemSettings), changed by the host in the HiveCraft app
 * and nowhere else: the game has no screen for them, and no command that changes one. The app hands a
 * change over as an order with the answer to a heartbeat (AppOrders: "setting"), and holds it in the setup
 * a world takes when it starts (SetupSync), so the app and the world say the same.
 *
 * The host, an operator of level 4 or the console, can read them:
 *
 *   /hivecraft settings             every setting and what it stands at
 *
 * What cannot be changed once the game has started (SystemSettings.LOCKED) is refused here.
 *
 * A change is written into the world's setup. View distance and simulation distance take effect at once
 * (WorldRules); what a team may have of computers, turtles, geo scanners and environment detectors is counted (TeamLimits); the rest is only recorded, like the setup itself, for the parts of HiveCraft that will act
 * on it. A world that was not set up on the Host Game screen has no setup: it shows the starting values, and
 * the first change gives it one.
 */
public final class LiveSettings {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int HOST_LEVEL = 4;
    private static final String TEAM_LIMITS = "team_limits";
    /** What stands for chunk-loading turtles per team among the values when turtles may load none. */
    public static final int NONE = -1;

    private LiveSettings() {
    }

    /** Every setting by id, each the whole number it is kept as: 15 for 1.5 where it is kept in tenths. */
    public static Map<String, Integer> values(MinecraftServer server) {
        JsonObject system = child(parse(HiveWorldData.get(server).setup()), "system");
        JsonObject limits = child(system, TEAM_LIMITS);
        Map<String, Integer> values = new LinkedHashMap<>();
        for (Num setting : SystemSettings.all()) {
            values.put(setting.id(), read(SystemSettings.teamLimit(setting) ? limits : system, setting));
        }
        // a world with no setup runs at the server's own distances
        if (!system.has(SystemSettings.VIEW.id())) values.put(SystemSettings.VIEW.id(), server.getPlayerList().getViewDistance());
        if (!system.has(SystemSettings.SIMULATION.id())) values.put(SystemSettings.SIMULATION.id(), server.getPlayerList().getSimulationDistance());
        JsonElement turtles = limits.get(SystemSettings.CHUNK_TURTLES);
        if (turtles != null && turtles.isJsonPrimitive() && !turtles.getAsBoolean()) values.put(SystemSettings.TURTLES_LOADING.id(), NONE);
        return values;
    }

    /** The view distance in a world's setup; 0 = it has none. */
    static int viewDistanceOf(String setup) {
        JsonObject system = child(parse(setup), "system");
        return system.has(SystemSettings.VIEW.id()) ? read(system, SystemSettings.VIEW) : 0;
    }

    /**
     * Changes one setting, if it may be changed. The value is the whole number the setting is kept as: 15
     * for 1.5 where it is kept in tenths.
     *
     * @return why not, or null when it was done
     */
    public static String apply(MinecraftServer server, String id, int value, String by) {
        Num setting = SystemSettings.byId(id);
        if (setting == null) return "there is no setting " + id;
        if (SystemSettings.LOCKED.contains(setting)) return id + " cannot be changed once the game has started";
        if (value < setting.min() || value > setting.max()) {
            return id + " goes from " + shown(setting, setting.min()) + " to " + shown(setting, setting.max());
        }
        int kept = setting.nearest(value);
        HiveWorldData data = HiveWorldData.get(server);
        JsonObject setup = parse(data.setup());
        JsonObject system = child(setup, "system");
        setup.add("system", system);
        JsonObject into = system;
        if (SystemSettings.teamLimit(setting)) {
            into = child(system, TEAM_LIMITS);
            system.add(TEAM_LIMITS, into);
        }
        if (setting.zeroUnlimited() && kept == 0) into.addProperty(setting.id(), "unlimited");
        else if (setting.divisor() > 1) into.addProperty(setting.id(), kept / (double) setting.divisor());
        else into.addProperty(setting.id(), kept);
        data.setSetup(new GsonBuilder().setPrettyPrinting().create().toJson(setup));
        if (setting.equals(SystemSettings.SIMULATION)) data.setSimulationDistance(kept);
        WorldRules.changed(server, setting, kept);
        LOGGER.info("HiveCraft: {} set {} to {}", by, id, shown(setting, kept));
        return null;
    }

    /**
     * A setting the host changed in the app (AppOrders). The value is as the app has it: 1.5 for a setting
     * kept in tenths, 0 for one that is off.
     *
     * @return why not, or null when it was done
     */
    public static String set(MinecraftServer server, String id, double value) {
        Num setting = SystemSettings.byId(id);
        return apply(server, id, (int) Math.round(value * (setting == null ? 1 : setting.divisor())), "the host, in the app,");
    }

    /** The console's way in: /hivecraft settings, which only lists them. The same root as Countdowns' command. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("settings")
                        .requires(source -> source.hasPermission(HOST_LEVEL))
                        .executes(context -> {
                            CommandSourceStack source = context.getSource();
                            values(source.getServer()).forEach((id, value) -> {
                                Num setting = SystemSettings.byId(id);
                                String words = id + " = " + (value == NONE ? "none" : shown(setting, value))
                                        + (SystemSettings.LOCKED.contains(setting) ? "  (fixed)" : "");
                                source.sendSuccess(() -> Component.literal(words), false);
                            });
                            return 1;
                        })));
    }

    /** A setting as it stands, in the words of the setup's pages: "View Distance: 12 chunks". */
    public static Component words(MinecraftServer server, Num setting) {
        int value = values(server).getOrDefault(setting.id(), setting.start());
        String key = "hivecraft.set." + setting.id();
        if (setting.zeroUnlimited() && value == 0) return Component.translatable(key + ".off");
        return Component.translatable(key, setting.divisor() > 1 ? String.format(Locale.ROOT, "%.1f", value / (double) setting.divisor()) : String.format(Locale.ROOT, "%,d", value));
    }

    private static String shown(Num setting, int value) {
        if (setting.zeroUnlimited() && value == 0) return "unlimited";
        return setting.divisor() > 1 ? String.format(Locale.ROOT, "%.1f", value / (double) setting.divisor()) : Integer.toString(value);
    }

    private static int read(JsonObject from, Num setting) {
        JsonElement value = from.get(setting.id());
        if (value == null || !value.isJsonPrimitive()) return setting.start();
        if (!value.getAsJsonPrimitive().isNumber()) return setting.zeroUnlimited() ? 0 : setting.start(); // "unlimited"
        return (int) Math.round(value.getAsDouble() * setting.divisor());
    }

    private static JsonObject parse(String setup) {
        if (setup.isEmpty()) return new JsonObject();
        try {
            return JsonParser.parseString(setup).getAsJsonObject();
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read the world's setup", e);
            return new JsonObject();
        }
    }

    /** The object of this name inside another, or an empty one that is not inside it yet. */
    private static JsonObject child(JsonObject of, String name) {
        JsonElement found = of.get(name);
        return found != null && found.isJsonObject() ? found.getAsJsonObject() : new JsonObject();
    }
}

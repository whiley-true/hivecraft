package com.whileytrue.hivecraft.world;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.net.SettingsPayload;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * The System settings of a world that is running (SystemSettings): shown to every player, with how the
 * server is doing right now, and changed by the host alone.
 *
 * The host is the player whose own game is the server, or on a server that runs on its own an operator of
 * level 4, or its console. A player's game asks and changes through the HiveCraft Settings screen
 * (SettingsRequestPayload, SettingsChangePayload); a console has two commands:
 *
 *   /hivecraft settings             every setting and what it stands at
 *   /hivecraft set <id> <value>     changes one; 0 is off where a setting can be off
 *
 * What cannot be changed once the game has started (SystemSettings.LOCKED) is refused here, whoever asks.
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

    private LiveSettings() {
    }

    /** Whether this player may change the settings. */
    public static boolean isHost(ServerPlayer player) {
        MinecraftServer server = player.server;
        return server.isSingleplayerOwner(player.getGameProfile()) || server.isDedicatedServer() && player.hasPermissions(HOST_LEVEL);
    }

    /** Tells a player the settings as they stand, whether they may change them, and how the server is doing. */
    public static void send(ServerPlayer player) {
        MinecraftServer server = player.server;
        int chunks = 0;
        for (ServerLevel level : server.getAllLevels()) chunks += level.getChunkSource().getLoadedChunksCount();
        Runtime runtime = Runtime.getRuntime();
        long mb = 1024L * 1024L;
        PacketDistributor.sendToPlayer(player, new SettingsPayload(values(server), isHost(player),
                server.getAverageTickTimeNanos() / 1_000_000f, chunks,
                (int) ((runtime.totalMemory() - runtime.freeMemory()) / mb), (int) (runtime.maxMemory() / mb)));
    }

    /** A player's game asks for a change. Anyone but the host is told the settings again and nothing more. */
    public static void change(ServerPlayer player, String id, int value) {
        if (isHost(player)) {
            String refused = apply(player.server, id, value, player.getGameProfile().getName());
            if (refused != null) LOGGER.warn("HiveCraft: {} asked to set {} to {}: {}", player.getGameProfile().getName(), id, value, refused);
        }
        send(player);
    }

    /** Every setting by id, as SettingsPayload carries them. */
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
        if (turtles != null && turtles.isJsonPrimitive() && !turtles.getAsBoolean()) values.put(SystemSettings.TURTLES_LOADING.id(), SettingsPayload.NONE);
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
    static String apply(MinecraftServer server, String id, int value, String by) {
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

    /** The console's way in: /hivecraft settings and /hivecraft set. The same root as Countdowns' command. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("settings")
                        .requires(source -> source.hasPermission(HOST_LEVEL))
                        .executes(context -> {
                            CommandSourceStack source = context.getSource();
                            values(source.getServer()).forEach((id, value) -> {
                                Num setting = SystemSettings.byId(id);
                                String words = id + " = " + (value == SettingsPayload.NONE ? "none" : shown(setting, value))
                                        + (SystemSettings.LOCKED.contains(setting) ? "  (fixed)" : "");
                                source.sendSuccess(() -> Component.literal(words), false);
                            });
                            return 1;
                        }))
                .then(Commands.literal("set")
                        .requires(source -> source.hasPermission(HOST_LEVEL))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        SystemSettings.all().stream().filter(setting -> !SystemSettings.LOCKED.contains(setting)).map(Num::id), builder))
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0)).executes(context -> {
                                    CommandSourceStack source = context.getSource();
                                    String id = StringArgumentType.getString(context, "id");
                                    Num setting = SystemSettings.byId(id);
                                    int value = (int) Math.round(DoubleArgumentType.getDouble(context, "value") * (setting == null ? 1 : setting.divisor()));
                                    String refused = apply(source.getServer(), id, value, source.getTextName());
                                    if (refused != null) {
                                        source.sendFailure(Component.literal(refused));
                                        return 0;
                                    }
                                    source.sendSuccess(() -> Component.literal(id + " = " + shown(setting, setting.nearest(value))), true);
                                    return 1;
                                })))));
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

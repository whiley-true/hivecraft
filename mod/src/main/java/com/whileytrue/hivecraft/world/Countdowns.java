package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.net.HudPayload;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * The two counters in the corner of every player's screen.
 *
 *   Forfeit      the time left for a team to found its hive. It runs from the moment the players are let
 *                go (WorldStart) for the days the host set on the Host Game screen, a day being 24000
 *                ticks of the game running: sleeping through a night does not shorten it. Until the
 *                players are let go it shows the whole time, standing still. Shown while there is time
 *                left; a world with no limit never shows it.
 *   Difficulty   the mobs' difficulty, shown from when it begins. The pack's script (hive_setup.js)
 *                decides both, and tells the mod with a command each time it sets the value:
 *                  /hivecraft difficulty <value>   it has begun, and stands at this
 *                  /hivecraft difficulty none      it has not begun
 *
 * This only counts and shows. Nothing happens to a team when its time runs out: that part of the forfeit
 * is not built.
 */
public final class Countdowns {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TICKS_PER_DAY = 24000;
    private static final int SEND_EVERY = 20; // ticks between one send to every player and the next

    private static int forfeitDays; // 0 = no limit

    private Countdowns() {
    }

    public static void started(MinecraftServer server) {
        forfeitDays = 0;
        String setup = HiveWorldData.get(server).setup();
        if (setup.isEmpty()) return;
        try {
            JsonObject world = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("world");
            JsonElement days = world == null ? null : world.get("forfeit_days");
            if (days != null && days.isJsonPrimitive() && days.getAsJsonPrimitive().isNumber()) forfeitDays = days.getAsInt(); // "off" otherwise
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read the world's setup, so it has no forfeit counter", e);
        }
    }

    public static void stopped() {
        forfeitDays = 0;
    }

    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        HiveWorldData data = HiveWorldData.get(server);
        if (data.startedAt() < 0 && WorldStart.running()) data.setStartedAt(server.overworld().getGameTime());
        if (server.getTickCount() % SEND_EVERY == 0) PacketDistributor.sendToAllPlayers(payload(server));
    }

    /** A player who joins is told at once, not at the next second. */
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, payload(player.server));
    }

    public static void commands(RegisterCommandsEvent event) {
        // the root asks for nothing: each command under it says who may run it (WorldStart's are the host's)
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("difficulty")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("none").executes(context -> {
                            HiveWorldData.get(context.getSource().getServer()).setDifficulty(HiveWorldData.NO_DIFFICULTY);
                            return 1;
                        }))
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0)).executes(context -> {
                            HiveWorldData.get(context.getSource().getServer()).setDifficulty(FloatArgumentType.getFloat(context, "value"));
                            return 1;
                        }))));
    }

    /** Ticks left for a team to found its hive: the whole time until the players are let go; 0 = none left, or no limit. */
    private static long forfeitLeft(MinecraftServer server) {
        if (forfeitDays <= 0) return 0;
        HiveWorldData data = HiveWorldData.get(server);
        long whole = (long) forfeitDays * TICKS_PER_DAY;
        return data.startedAt() < 0 ? whole : Math.max(0, data.startedAt() + whole - server.overworld().getGameTime());
    }

    private static HudPayload payload(MinecraftServer server) {
        return new HudPayload(forfeitLeft(server), HiveWorldData.get(server).difficulty());
    }

    /**
     * What the app is told of the world's time with every heartbeat ("clock"): day (the day of the world,
     * from 1), time (ticks into that day, 0 to 23999, 0 being six in the morning), played_ticks (ticks of
     * the game running since the players were first let go; left out until they are), forfeit_ticks (ticks
     * left to found a hive; left out in a world with no limit) and difficulty (the mobs' difficulty; left
     * out until it has begun).
     */
    public static JsonObject clock(MinecraftServer server) {
        HiveWorldData data = HiveWorldData.get(server);
        long dayTime = server.overworld().getDayTime();
        JsonObject clock = new JsonObject();
        clock.addProperty("day", dayTime / TICKS_PER_DAY + 1);
        clock.addProperty("time", dayTime % TICKS_PER_DAY);
        if (data.startedAt() >= 0) clock.addProperty("played_ticks", Math.max(0, server.overworld().getGameTime() - data.startedAt()));
        if (forfeitDays > 0) clock.addProperty("forfeit_ticks", forfeitLeft(server));
        if (data.difficulty() != HiveWorldData.NO_DIFFICULTY) clock.addProperty("difficulty", data.difficulty());
        return clock;
    }
}

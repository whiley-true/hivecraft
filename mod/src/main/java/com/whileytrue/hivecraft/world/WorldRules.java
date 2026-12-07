package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent;

/** The rules a host sets on the Host Game screen that the game has no setting for, enforced on the server. */
public final class WorldRules {
    private static final int TICKS_PER_DAY = 24000;

    /** The simulation distance of the world this game is running, where it has one of its own; 0 = it has not. */
    private static volatile int simulationDistance;
    /** A view distance the host has just set, for the host's own game to take up where it is the server;
     *  0 = none waiting. */
    private static volatile int viewChange;
    /** The port the world this game is running is open to other players on; 0 = it was not set up on the
     *  Host Game screen, and is opened by nobody but the host. */
    private static volatile int hostPort;

    private WorldRules() {
    }

    /** A world's view and simulation distance are chosen at setup, and the host may change them while it
     *  runs (LiveSettings). A server that runs on its own is told them here; a player's own game takes them
     *  from their video settings, where HiveCraftClient holds the simulation distance to the world's. */
    public static void started(MinecraftServer server) {
        HiveWorldData data = HiveWorldData.get(server);
        simulationDistance = data.simulationDistance();
        // no player sees real coordinates (docs/multiplayer.md): with this rule on, the debug screen (F3)
        // leaves out the position, the chunk and the block looked at. Put back on at every start, so it
        // cannot stay switched off.
        if (!data.setup().isEmpty()) server.getGameRules().getRule(GameRules.RULE_REDUCEDDEBUGINFO).set(true, server);
        hostPort = data.setup().isEmpty() ? 0 : portOf(data.setup());
        if (server.isDedicatedServer()) {
            if (simulationDistance > 0) server.getPlayerList().setSimulationDistance(simulationDistance);
            int view = LiveSettings.viewDistanceOf(data.setup());
            if (view > 0) server.getPlayerList().setViewDistance(view);
        }
    }

    /** The host has changed a setting while the world runs: the two the game itself has are put to work. */
    static void changed(MinecraftServer server, Num setting, int value) {
        if (setting.equals(SystemSettings.VIEW)) {
            if (server.isDedicatedServer()) server.getPlayerList().setViewDistance(value);
            else viewChange = value;
        } else if (setting.equals(SystemSettings.SIMULATION)) {
            simulationDistance = value;
            if (server.isDedicatedServer()) server.getPlayerList().setSimulationDistance(value);
        }
    }

    public static void stopped() {
        simulationDistance = 0;
        viewChange = 0;
        hostPort = 0;
    }

    /** The port in a world's setup: under "network", or under "system" in a world set up before there was
     *  a Network page. A world set up before the port was asked for gets the game's own. */
    private static int portOf(String setup) {
        try {
            JsonObject json = JsonParser.parseString(setup).getAsJsonObject();
            JsonObject network = json.getAsJsonObject("network");
            JsonObject system = network != null && network.has("port") ? network : json.getAsJsonObject("system");
            int port = system != null && system.has("port") ? system.get("port").getAsInt() : HostSettings.DEFAULT_PORT;
            return port >= HostSettings.LOWEST_PORT && port <= HostSettings.HIGHEST_PORT ? port : HostSettings.DEFAULT_PORT;
        } catch (RuntimeException e) {
            return HostSettings.DEFAULT_PORT;
        }
    }

    /** Every game is a multiplayer game: a world set up on the Host Game screen is opened to other players
     *  on this port as soon as its host is in it (HiveCraftClient does the opening). 0 = not such a world. */
    public static int hostPort() {
        return hostPort;
    }

    public static int simulationDistance() {
        return simulationDistance;
    }

    /** The view distance the host has just set, once: 0 when there is none, or it has been taken. */
    public static int takeViewChange() {
        int view = viewChange;
        viewChange = 0;
        return view;
    }

    /** Starving to death off: hunger takes a player down to half a heart and no further, as the game
     *  itself does on Normal. AFK starves off: hunger does not hurt a player who is away at all (Afk). */
    public static void starving(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !event.getSource().is(DamageTypes.STARVE)) return;
        if (Afk.spared(player) || player.getHealth() <= 1.0F && !HiveWorldData.get(player.server).starvingKills()) {
            event.setCanceled(true);
        }
    }

    /** No phantoms for a player until they have gone the world's number of days without sleep. After that
     *  the game's own odds apply; it never sends them before its own three days. */
    public static void insomnia(PlayerSpawnPhantomsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        int days = HiveWorldData.get(player.server).insomniaDays();
        int awake = player.getStats().getValue(Stats.CUSTOM.get(Stats.TIME_SINCE_REST));
        if (awake < days * TICKS_PER_DAY) {
            event.setResult(PlayerSpawnPhantomsEvent.Result.DENY);
        }
    }
}

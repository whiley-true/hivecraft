package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.net.HoldPayload;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * When the players of a world may move. A world set up on the Host Game screen has a player start type,
 * chosen on the setup summary:
 *
 *   Equal   nobody moves until the world is pregenerated and every starting player has been online once,
 *           so nobody has a head start
 *   Any     nobody moves until the world is pregenerated
 *
 * The starting players are the ones the host ticked as starting on the app's Set up game page
 * ("starting_players" in the setup's teams). A setup from before the app had them names none: for such a
 * world they are, as they were, the whitelisted players, those a place is kept for on a team, and each
 * team's leader.
 *
 * Until then the game is held: every player who is in it stands where they are. They can look around, chat
 * and use their inventory; they cannot walk or jump, they cannot reach a block or a mob to mine, build,
 * open or hit it, and nothing can hurt them. Words above the hotbar say what is being waited for, over as
 * many lines as the player's window needs.
 * Spectators are left alone.
 *
 * A world with no pregeneration (the radius is off, or Chunky is not installed) counts as pregenerated. A
 * world where the host named nobody has nobody to wait for. A world that was not set up on the Host Game
 * screen, or was set up before there was a start type, is never held.
 *
 * The game is also held, at any time and not only at its start, while the HiveCraft app is not running and
 * paired with this world (AppLink). That goes for every world set up on the Host Game screen, whenever it
 * was made, and for every world on a server that runs on its own: one with no pairing key is held until it
 * has one. It is held too once the host has submitted another setup in the app than the one this world
 * took when it started: restarting the world takes the new one (SetupSync), and until then nothing in it
 * moves; where the host has said so in the app, the world restarts by itself (SetupRestart). And it is held
 * for as long as the host has it frozen from the app's own pages (AppLink.frozen), a switch they flip back. Only a world with no setup in a player's own game, and the test server, are left alone. The
 * host has two commands for it, and is the player whose own game is the server, an operator of level 4, or
 * the console:
 *
 *   /hivecraft app                  how the link stands
 *   /hivecraft app <address>        where the app answers, if not at 127.0.0.1:8200
 *   /hivecraft pair <key>           the app's pairing key, from its Set up game page
 *   /hivecraft resume               lets the game go on after a team's defeat held it
 *
 * For now a team's defeat holds the game too (Teams.defeat; the host, 2026-12-13), until the host resumes it
 * with that command or by freezing and unfreezing the game in the app.
 *
 * The world is made before play starts round each place players start at: the middle of each team's zone,
 * one after another, where teams have zones of their own, and the world's spawn otherwise.
 *
 * Whatever the game is held for, the world is frozen as well as the players, as /tick freeze does it:
 * nothing grows, burns, or moves, mobs stand still, and no time passes. That goes for the pregeneration
 * too, which needs no ticking to make chunks. A frozen game never lets go of the chunks a mod asked for
 * once (it only counts their time while it runs), so every chunk Chunky made would stay in memory: while
 * the world is frozen by this, the counting is done here instead.
 */
public final class WorldStart {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation HELD = ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "held");
    /** Takes the whole of an attribute away: a player with no speed and no jump stays put on their own
     *  screen too, with none of the snapping back that correcting them from the server alone would show.
     *  With no reach they have no block or mob under the crosshair, so their own game never starts to
     *  mine, place, open or hit; the server refuses those besides (the listeners at the bottom). */
    private static final AttributeModifier STILL = new AttributeModifier(HELD, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final List<Holder<Attribute>> STILLED = List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH,
            Attributes.BLOCK_BREAK_SPEED, Attributes.BLOCK_INTERACTION_RANGE, Attributes.ENTITY_INTERACTION_RANGE);
    private static final boolean WAYSTONES = net.neoforged.fml.ModList.get().isLoaded("waystones"); // the world's waystones are told to the app
    private static final boolean CLAIMS = net.neoforged.fml.ModList.get().isLoaded("ftbchunks") && net.neoforged.fml.ModList.get().isLoaded("ftbteams"); // teams' claims are told to the app
    private static final int BEGIN_AFTER = 100; // ticks a server runs before the pregeneration is begun: Chunky is ready by then
    private static final int SAY_EVERY = 20; // ticks between the lines above the hotbar: one fades after about three seconds
    private static final double DRIFT = 0.5; // blocks a held player may be carried (water, a push) before being put back
    private static final int CHECK_EVERY = 100; // ticks between heartbeats to the app
    private static final int PLACES_EVERY = 2; // ticks between sayings of where the watched players are (Whereabouts)
    private static final int HOST_LEVEL = 4;

    /** What the game is held for; NONE = it is not. */
    private enum Hold { NONE, APP, HOST, DEFEAT, PREGENERATION, PLAYERS }

    /** Where a held player stands. Only across: they still fall to the ground. */
    private record Place(ResourceKey<Level> level, double x, double z) {
    }

    private static boolean applies; // whether the world running has a start type at all
    private static AppLink app; // the link to the app; null = this world is not one that needs it
    private static boolean froze; // whether the world is frozen, and by this
    private static boolean equal;
    private static List<String> awaited = List.of(); // the players the host named, in lower case
    private static int radius; // of the pregeneration, in blocks; 0 = none
    private static int ticks;
    private static boolean begun; // whether this server has begun, or carried on with, the pregeneration
    private static volatile int progress; // of the pregeneration, in percent
    private static Hold hold = Hold.NONE;
    private static boolean hostFroze; // whether the host had the game frozen from the app at the last tick
    private static final Map<UUID, Place> places = new HashMap<>();

    private WorldStart() {
    }

    public static void started(MinecraftServer server) {
        stopped();
        String setup = HiveWorldData.get(server).setup();
        // the test server is left alone, whatever its world holds: its tests need the world to run
        if (!(server instanceof GameTestServer) && (!setup.isEmpty() || server.isDedicatedServer())) link(server);
        if (setup.isEmpty()) return;
        try {
            JsonObject json = JsonParser.parseString(setup).getAsJsonObject();
            JsonObject system = json.getAsJsonObject("system");
            JsonElement around = system == null ? null : system.get("pregeneration_radius");
            radius = around != null && around.getAsJsonPrimitive().isNumber() ? around.getAsInt() : 0; // "off" otherwise

            JsonObject teams = json.getAsJsonObject("teams");
            JsonObject world = json.getAsJsonObject("world");
            if (world == null || !world.has("player_start_type")) return;
            equal = "equal".equals(world.get("player_start_type").getAsString());

            LinkedHashSet<String> names = new LinkedHashSet<>();
            boolean ticked = teams != null && teams.has("starting_players") && teams.get("starting_players").isJsonArray();
            if (ticked) {
                teams.getAsJsonArray("starting_players").forEach(name -> names.add(name.getAsString().toLowerCase(Locale.ROOT)));
            }
            if (!ticked && teams != null && teams.has("whitelisted")) {
                teams.getAsJsonArray("whitelisted").forEach(name -> names.add(name.getAsString().toLowerCase(Locale.ROOT)));
            }
            if (!ticked && teams != null && teams.has("teams")) {
                for (JsonElement entry : teams.getAsJsonArray("teams")) {
                    JsonObject team = entry.getAsJsonObject();
                    if (team.has("reserved_for")) {
                        team.getAsJsonArray("reserved_for").forEach(name -> names.add(name.getAsString().toLowerCase(Locale.ROOT)));
                    }
                    String leader = team.has("leader") ? team.get("leader").getAsString().toLowerCase(Locale.ROOT) : "";
                    if (!leader.isBlank() && !leader.equals("random")) names.add(leader); // "random" = no leader was named
                }
            }
            names.remove("");
            awaited = List.copyOf(names);
            applies = true;
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read the world's setup, so its start is not held", e);
        }
    }

    /** Makes the link from what the world holds: at the start, and again when the host changes either half. */
    private static void link(MinecraftServer server) {
        HiveWorldData data = HiveWorldData.get(server);
        app = new AppLink(data.app(), data.appKey(), data.worldId(), server.getWorldData().getLevelName(), data.setupStamp());
        if (app.state() == AppLink.State.UNPAIRED) {
            LOGGER.warn("HiveCraft: this world is not paired with the app, so it is frozen: /hivecraft pair <key>, with a key made on the app's Set up game page");
        }
        app.check();
    }

    public static void stopped() {
        AppWaypoints.stopped();
        applies = false;
        app = null;
        froze = false;
        equal = false;
        awaited = List.of();
        radius = 0;
        ticks = 0;
        begun = false;
        progress = 0;
        hold = Hold.NONE;
        places.clear();
        GameEvents.stopped();
        SetupRestart.stopped();
    }

    /** Whether the players may move: the game is not held, for whatever reason. The forfeit is counted
     *  from the first time this is so (Countdowns). */
    public static boolean running() {
        if (!applies && app == null) return true;
        return ticks > 0 && hold == Hold.NONE;
    }

    public static void tick(ServerTickEvent.Post event) {
        if (!applies && app == null) return;
        MinecraftServer server = event.getServer();
        HiveWorldData data = HiveWorldData.get(server);
        ticks++;
        if (app != null && ticks % CHECK_EVERY == 0) {
            AppOrders.carryOut(server, app); // what the app handed over with its last answer
            MapPull.askNamed(server, app.takeMapPulls()); // the maps the app's Map page asked for, all at once
            if (app.up()) GameRecord.warn(server, app.recordViews()); // the host opened the app's record of the game: its players are told
            if (!Teams.all().isEmpty()) {
                app.tell(Teams.roster(server));
                app.tellHoldings(TeamReport.holdings(server));
                app.tellStats(PlayerStats.of(server));
                GameEvents.lunar(server);
                if (CLAIMS) app.tellClaims(com.whileytrue.hivecraft.compat.AppClaims.report(server)); // which chunks each team holds
                if (WAYSTONES) app.tellWaystones(com.whileytrue.hivecraft.compat.WaystoneReport.report(server)); // the world's waystones, and who has found each
            }
            app.tell(Countdowns.clock(server));
            app.check();
        }
        // where the players are whose View Location window is open in the app, for as long as it names any
        if (app != null && ticks % PLACES_EVERY == 0 && app.up() && !app.watching().isEmpty()) app.tellPlaces(Whereabouts.of(server, app.watching()));
        if (app != null) AppWaypoints.tick(server, app.waypoints(), app.deaths(), app.waystonesHidden()); // the waypoints set in the app, to each player's own game
        if (app != null) SetupRestart.tick(server, app.restart(), app.up()); // a changed setup, where the host has restarts on
        if (applies && !data.pregenerated() && !begun && ticks >= BEGIN_AFTER) {
            begun = true;
            boolean running = radius > 0 && pregenerate(server, data.pregenerationBegun());
            if (running) data.setPregenerationBegun();
            else data.setPregenerated(); // nothing to make, or nothing to make it with
        }

        // a defeat holds the game until the host resumes it: by command, or by freezing and unfreezing it in the app
        boolean hostFreezes = app != null && app.frozen();
        if (hostFroze && !hostFreezes) data.setHeldForDefeat(false);
        hostFroze = hostFreezes;
        hold = app != null && !app.up() ? Hold.APP
                : hostFreezes ? Hold.HOST
                : data.heldForDefeat() ? Hold.DEFEAT
                : applies && !data.pregenerated() ? Hold.PREGENERATION
                : applies && equal && waitingFor(data) > 0 ? Hold.PLAYERS
                : Hold.NONE;
        if (froze != (hold != Hold.NONE)) {
            froze = hold != Hold.NONE;
            server.tickRateManager().setFrozen(froze);
            LOGGER.info(froze ? "HiveCraft: the game is held, so the world is frozen" : "HiveCraft: the world runs");
        }
        if (froze) {
            // the game's own count of how long a chunk has been asked for, which stops with the world
            for (ServerLevel level : server.getAllLevels()) level.getChunkSource().distanceManager.purgeStaleTickets();
        }
        Component waiting = switch (hold) {
            case APP -> Component.translatable("hivecraft.hold.app." + app.state().name().toLowerCase(Locale.ROOT));
            case HOST -> Component.translatable("hivecraft.hold.host");
            case DEFEAT -> Component.translatable("hivecraft.hold.defeat");
            case PREGENERATION -> Component.translatable("hivecraft.hold.pregeneration", progress);
            case PLAYERS -> Component.translatable("hivecraft.hold.players", waitingFor(data));
            case NONE -> null;
        };
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // with the game running, a player with neither a team nor a spectator's place is still held (Teams)
            boolean teamless = hold == Hold.NONE && Teams.unplaced(player);
            if (hold == Hold.NONE && !teamless || player.isSpectator()) {
                if (places.containsKey(player.getUUID())) release(player);
            } else {
                hold(player);
                // their own game draws it above the hotbar, over as many lines as its window needs (HoldPayload)
                if (ticks % SAY_EVERY == 0) PacketDistributor.sendToPlayer(player, new HoldPayload(teamless ? Teams.waiting(player) : waiting));
            }
        }
    }

    /** Makes the world round the next place that is not made yet: each team's zone in turn where teams have
     *  zones of their own, the world's spawn otherwise (FirstStart.centres). False when it could not be begun. */
    private static boolean pregenerate(MinecraftServer server, boolean begunBefore) {
        HiveWorldData data = HiveWorldData.get(server);
        List<net.minecraft.core.BlockPos> centres = FirstStart.centres(server);
        int place = Math.min(data.pregenerationPlace(), centres.size() - 1), places = centres.size();
        return Pregeneration.begin(server, centres.get(place), radius, begunBefore, percent -> progress = (place * 100 + percent) / places, () -> {
            HiveWorldData now = HiveWorldData.get(server);
            now.setPregenerationPlace(place + 1);
            if (place + 1 < places && pregenerate(server, false)) return;
            LOGGER.info("HiveCraft: the world is pregenerated");
            now.setPregenerated();
        });
    }

    /** Whether a player of this name said in the app that they will watch the game (AppLink.spectators). */
    public static boolean wantsToWatch(String name) {
        return app != null && app.spectators().contains(name.toLowerCase(Locale.ROOT));
    }

    /** Whether this world has a link to the app, and the app is answering it. */
    public static boolean linked() {
        return app != null && app.up();
    }

    /** Hands something to the app with the world's pairing key (AppLink.put); nothing happens in a world with no link. */
    public static void upload(String path, byte[] body, String type) {
        if (app != null) app.put(path, body, type);
    }

    /** As upload, and what the app answered is handed on (on a thread of its own): its words, or null where it did not take it. */
    public static void upload(String path, byte[] body, String type, java.util.function.Consumer<String> answer) {
        if (app != null) app.put(path, body, type, answer);
        else answer.accept(null);
    }

    /** Whether a command comes from the host: the player whose own game is the server, an operator of level 4, or the console. */
    static boolean host(CommandSourceStack source) {
        if (source.hasPermission(HOST_LEVEL)) return true;
        ServerPlayer player = source.getPlayer();
        return player != null && source.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    private static int say(CommandSourceStack source) {
        HiveWorldData data = HiveWorldData.get(source.getServer());
        String state = app == null ? "not needed" : app.state().name().toLowerCase(Locale.ROOT);
        source.sendSuccess(() -> Component.translatable("hivecraft.app.status", data.app(), Component.translatable("hivecraft.app.state." + state)), false);
        return 1;
    }

    /** The host's commands for the link to the app. Neither repeats the key, and neither is told to the
     *  other operators. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("app")
                        .requires(WorldStart::host)
                        .executes(context -> say(context.getSource()))
                        .then(Commands.argument("address", StringArgumentType.greedyString()).executes(context -> {
                            MinecraftServer server = context.getSource().getServer();
                            HiveWorldData.get(server).setApp(StringArgumentType.getString(context, "address"));
                            link(server);
                            return say(context.getSource());
                        })))
                .then(Commands.literal("resume")
                        .requires(WorldStart::host)
                        .executes(context -> {
                            HiveWorldData data = HiveWorldData.get(context.getSource().getServer());
                            boolean held = data.heldForDefeat();
                            data.setHeldForDefeat(false);
                            context.getSource().sendSuccess(() -> Component.translatable(held ? "hivecraft.hold.resumed" : "hivecraft.hold.not_held"), true);
                            return held ? 1 : 0;
                        }))
                .then(Commands.literal("pair")
                        .requires(WorldStart::host)
                        .then(Commands.argument("key", StringArgumentType.greedyString()).executes(context -> {
                            MinecraftServer server = context.getSource().getServer();
                            HiveWorldData.get(server).setAppKey(StringArgumentType.getString(context, "key"));
                            link(server);
                            context.getSource().sendSuccess(() -> Component.translatable("hivecraft.app.pairing"), false);
                            return 1;
                        }))));
    }

    /** How many of the players the host named have never been online. */
    private static int waitingFor(HiveWorldData data) {
        int missing = 0;
        for (String name : awaited) {
            if (!data.seen(name)) missing++;
        }
        return missing;
    }

    private static void hold(ServerPlayer player) {
        for (Holder<Attribute> attribute : STILLED) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null && !instance.hasModifier(HELD)) instance.addTransientModifier(STILL);
        }
        Place place = places.get(player.getUUID());
        if (place == null || place.level() != player.level().dimension()) {
            places.put(player.getUUID(), new Place(player.level().dimension(), player.getX(), player.getZ()));
        } else if (Math.abs(player.getX() - place.x()) > DRIFT || Math.abs(player.getZ() - place.z()) > DRIFT) {
            player.teleportTo(place.x(), player.getY(), place.z());
        }
    }

    private static void release(ServerPlayer player) {
        places.remove(player.getUUID());
        for (Holder<Attribute> attribute : STILLED) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null) instance.removeModifier(HELD);
        }
    }

    /** Every player who comes online is remembered: Equal waits for each player the host named to have. */
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) HiveWorldData.get(player.server).see(player.getGameProfile().getName());
    }

    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        places.remove(event.getEntity().getUUID());
    }

    /** A player who comes back to life is held where they come back, not where they were. */
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        places.remove(event.getEntity().getUUID());
    }

    /** A player who cannot move cannot run or fight back, so nothing hurts them while the game is held. */
    public static void protect(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && held(player)) event.setCanceled(true);
    }

    /** Whether this player is one the game is holding: everyone while the game is held, and at any time a
     *  player with neither a team nor a spectator's place. Only where the game is one that is ever held. */
    private static boolean held(Player player) {
        if (!applies && app == null || !(player instanceof ServerPlayer) || player.isSpectator()) return false;
        return hold != Hold.NONE || Teams.unplaced(player);
    }

    // A held player has no reach, so their own game asks for none of these. The server refuses them all
    // the same: a game that was changed, or one that has not heard of the hold yet, may still ask.

    public static void noMining(BlockEvent.BreakEvent event) {
        if (held(event.getPlayer())) event.setCanceled(true);
    }

    public static void noBlockUse(PlayerInteractEvent.RightClickBlock event) {
        if (held(event.getEntity())) event.setCanceled(true);
    }

    public static void noMobUse(PlayerInteractEvent.EntityInteract event) {
        if (held(event.getEntity())) event.setCanceled(true);
    }

    public static void noHitting(AttackEntityEvent event) {
        if (held(event.getEntity())) event.setCanceled(true);
    }
}

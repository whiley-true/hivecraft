package com.whileytrue.hivecraft;

import com.whileytrue.hivecraft.chest.TeamChest;
import com.whileytrue.hivecraft.compat.ForceFields;
import com.whileytrue.hivecraft.compat.FtbClaims;
import com.whileytrue.hivecraft.compat.FtbParties;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.colony.ColonyRules;
import com.whileytrue.hivecraft.hive.HiveLands;
import com.whileytrue.hivecraft.hive.HiveMind;
import com.whileytrue.hivecraft.hive.ReinforcedGlass;
import com.whileytrue.hivecraft.compat.PeripheralTargets;
import com.whileytrue.hivecraft.net.HoldPayload;
import com.whileytrue.hivecraft.net.HudPayload;
import com.whileytrue.hivecraft.net.MapRequestPayload;
import com.whileytrue.hivecraft.net.MapTilePayload;
import com.whileytrue.hivecraft.potion.Trespass;
import com.whileytrue.hivecraft.turtle.TurtleOwners;
import com.whileytrue.hivecraft.potion.TrespassLimit;
import com.whileytrue.hivecraft.world.Countdowns;
import com.whileytrue.hivecraft.world.CommandVotes;
import com.whileytrue.hivecraft.world.FirstStart;
import com.whileytrue.hivecraft.world.HostCommands;
import com.whileytrue.hivecraft.world.MapPull;
import com.whileytrue.hivecraft.world.RaidRules;
import com.whileytrue.hivecraft.world.HostSettings;
import com.whileytrue.hivecraft.world.PocketLimit;
import com.whileytrue.hivecraft.world.ServerSetup;
import com.whileytrue.hivecraft.world.SetupSync;
import com.whileytrue.hivecraft.world.StopGuard;
import com.whileytrue.hivecraft.world.TeamAlliances;
import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.Teams;
import com.whileytrue.hivecraft.world.LiveSettings;
import com.whileytrue.hivecraft.world.WorldRules;
import com.whileytrue.hivecraft.world.WorldStart;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** HiveCraft's own mod, rebuilt for v2 one feature at a time. What it does on a client is in HiveCraftClient. */
@Mod(HiveCraft.ID)
public class HiveCraft {
    public static final String ID = "hivecraft";
    private static final Logger LOG = LoggerFactory.getLogger(ID);
    /** Where the cameras say what went wrong (client/Viewfinder, client/PhotoScreen). */
    public static final Logger LOG_CAMERA = LoggerFactory.getLogger(ID + "/camera");

    public HiveCraft(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, HiveConfig.SPEC);
        TeamChest.register(modBus);
        ReinforcedGlass.register(modBus);
        HiveMind.register(modBus);
        com.whileytrue.hivecraft.compat.WaystoneRules.register(modBus); // the Waystone Fragment, and the wild stones' rules
        // what v1's mod added, all of it built on CC: Tweaked (asked here: HiveKit cannot be loaded without it)
        if (ModList.get().isLoaded("computercraft")) HiveKit.register(modBus);
        // whose each turtle is, and how many of a team's may load chunks: with CC: Tweaked, whose turtles they are
        if (ModList.get().isLoaded("computercraft")) {
            TurtleOwners.register();
            NeoForge.EVENT_BUS.addListener(TurtleOwners::placing);
            NeoForge.EVENT_BUS.addListener(TurtleOwners::tick);
        }
        // the Backpack Manager and its link: only with CC: Tweaked and Sophisticated Backpacks installed
        // (asked here, not of BackpackGear: that class cannot even be loaded without CC: Tweaked)
        if (ModList.get().isLoaded("computercraft") && ModList.get().isLoaded("sophisticatedbackpacks")) BackpackGear.register(modBus);
        Trespass.register(modBus);
        com.whileytrue.hivecraft.camera.Cameras.register(modBus); // the digital camera, the selfie stick and the selfie camera
        // force fields that can be hit, and worked by a computer: only with Modular Force Field System installed
        if (ModList.get().isLoaded(ForceFields.MFFS)) ForceFields.register(modBus);
        // the game's teams as FTB Teams parties: only with FTB Teams installed
        if (ModList.get().isLoaded(FtbParties.FTB_TEAMS)) FtbParties.register(modBus);
        // who may claim chunks and keep them loaded, and how many: only with FTB Chunks and FTB Teams installed
        if (ModList.get().isLoaded(FtbClaims.FTB_CHUNKS) && ModList.get().isLoaded(FtbParties.FTB_TEAMS)) FtbClaims.register();
        // where a colony may be founded, and what entering an enemy's does: only with MineColonies installed
        if (ModList.get().isLoaded("minecolonies")) ColonyRules.register();
        // what the server tells every client: the counters in the corner of the screen, what the game is held
        // for, and that its map is asked for; and the map a player's game sends back
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToClient(HudPayload.TYPE, HudPayload.CODEC, (payload, context) -> HudPayload.setLatest(payload))
                .playToClient(HoldPayload.TYPE, HoldPayload.CODEC, (payload, context) -> HoldPayload.setLatest(payload))
                .playToClient(MapRequestPayload.TYPE, MapRequestPayload.CODEC, (payload, context) -> MapRequestPayload.setWaiting(payload))
                .playToClient(com.whileytrue.hivecraft.net.WaypointsPayload.TYPE, com.whileytrue.hivecraft.net.WaypointsPayload.CODEC, (payload, context) -> com.whileytrue.hivecraft.net.WaypointsPayload.setWaiting(payload))
                .playToServer(MapTilePayload.TYPE, MapTilePayload.CODEC, (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) MapPull.piece(player, payload);
                })
                .playToServer(com.whileytrue.hivecraft.net.PhotoPayload.TYPE, com.whileytrue.hivecraft.net.PhotoPayload.CODEC, (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) com.whileytrue.hivecraft.camera.Photos.piece(player, payload);
                })
                // how far out a player holds their camera for a selfie, and the same told to those who see them
                .playToServer(com.whileytrue.hivecraft.net.SelfiePayload.TYPE, com.whileytrue.hivecraft.net.SelfiePayload.CODEC, (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) com.whileytrue.hivecraft.camera.Selfies.asked(player, payload);
                })
                .playToClient(com.whileytrue.hivecraft.net.SelfieShownPayload.TYPE, com.whileytrue.hivecraft.net.SelfieShownPayload.CODEC,
                        (payload, context) -> com.whileytrue.hivecraft.camera.Selfies.shown(payload)));
        com.whileytrue.hivecraft.camera.Selfies.register();
        NeoForge.EVENT_BUS.addListener(com.whileytrue.hivecraft.camera.Photos::left);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            HostSettings.applyTo(event.getServer());
            ServerSetup.applyTo(event.getServer());
            SetupSync.applyTo(event.getServer()); // a world takes the app's setup each time it starts
            RaidRules.applyTo(event.getServer()); // and its raids are as that setup has them
            CommandVotes.started(event.getServer());
            HostCommands.started(event.getServer());
            MapPull.started(event.getServer());
            Teams.started(event.getServer()); // after the two above, which give a world its setup
            TrespassLimit.started(event.getServer());
            WorldRules.started(event.getServer());
            WorldStart.started(event.getServer());
            Countdowns.started(event.getServer());
            // a changed Advanced Peripherals must not pass unnoticed: say whether the patch took
            PeripheralTargets.patchApplied().ifPresent(applied -> {
                if (applied) LOG.info("Advanced Peripherals: transfers to network peripherals are off");
                else LOG.error("Advanced Peripherals is NOT patched: its peripherals can move items through the network");
            });
            if (ModList.get().isLoaded(ForceFields.MFFS)) {
                if (ForceFields.patchApplied()) LOG.info("Modular Force Field System: projectors have a run time and a breach time");
                else LOG.error("Modular Force Field System is NOT patched: a projector runs for ever and comes back at once after a breach");
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent event) -> StopGuard.stopping());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) -> StopGuard.clear());
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            StopGuard.clear();
            Teams.stopped();
            CommandVotes.stopped();
            HostCommands.stopped();
            RaidRules.stopped();
            MapPull.stopped();
            TrespassLimit.stopped();
            WorldRules.stopped();
            WorldStart.stopped();
            Countdowns.stopped();
        });
        NeoForge.EVENT_BUS.addListener(WorldStart::tick);
        com.whileytrue.hivecraft.world.Earned.register(); // experience and kills that count for the score: not a spawner's
        com.whileytrue.hivecraft.world.Afk.register(); // who is away from their keyboard, and spared hunger meanwhile; before RecordTracker, which asks it
        com.whileytrue.hivecraft.world.RecordTracker.register(); // streaks, near misses, deaths in detail and firsts, for the app's record of the game
        com.whileytrue.hivecraft.world.GameEvents.register(); // deaths, bosses and first journeys, for the app's Events page
        NeoForge.EVENT_BUS.addListener(WorldStart::joined);
        NeoForge.EVENT_BUS.addListener(WorldStart::left);
        NeoForge.EVENT_BUS.addListener(WorldStart::respawned);
        NeoForge.EVENT_BUS.addListener(WorldStart::protect);
        NeoForge.EVENT_BUS.addListener(WorldStart::noMining);
        NeoForge.EVENT_BUS.addListener(WorldStart::noBlockUse);
        NeoForge.EVENT_BUS.addListener(WorldStart::noMobUse);
        NeoForge.EVENT_BUS.addListener(WorldStart::noHitting);
        NeoForge.EVENT_BUS.addListener(WorldRules::starving);
        NeoForge.EVENT_BUS.addListener(WorldRules::insomnia);
        NeoForge.EVENT_BUS.addListener(Countdowns::tick); // after WorldStart's, which decides whether the game is held
        NeoForge.EVENT_BUS.addListener(Countdowns::joined);
        NeoForge.EVENT_BUS.addListener(Countdowns::commands);
        NeoForge.EVENT_BUS.addListener(LiveSettings::commands);
        NeoForge.EVENT_BUS.addListener(WorldStart::commands);
        NeoForge.EVENT_BUS.addListener(Teams::commands);
        NeoForge.EVENT_BUS.addListener(TeamAlliances::commands);
        NeoForge.EVENT_BUS.addListener(Teams::joined);
        NeoForge.EVENT_BUS.addListener(Teams::tick);
        NeoForge.EVENT_BUS.addListener(HiveLands::crafted); // a HiveMind component crafted by hand is its team's, made
        NeoForge.EVENT_BUS.addListener(HiveLands::breaking); // a team's hive is not broken, but by an enemy in a deathmatch
        NeoForge.EVENT_BUS.addListener(HiveLands::drops); // and then it is destroyed, not dropped
        NeoForge.EVENT_BUS.addListener(com.whileytrue.hivecraft.hive.HiveGate::placing); // computers, turtles and Refined Storage wait for a founded hive
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH, com.whileytrue.hivecraft.hive.HiveGate::using); // and so does opening a pocket computer
        NeoForge.EVENT_BUS.addListener(HiveLands::placing); // before the limits: what is refused here is not counted
        NeoForge.EVENT_BUS.addListener(TeamLimits::placing);
        NeoForge.EVENT_BUS.addListener(PocketLimit::tick);
        NeoForge.EVENT_BUS.addListener(PocketLimit::pickingUp);
        NeoForge.EVENT_BUS.addListener(PocketLimit::crafted);
        NeoForge.EVENT_BUS.addListener(PocketLimit::expired);
        NeoForge.EVENT_BUS.addListener(PocketLimit::leaving);
        NeoForge.EVENT_BUS.addListener(PocketLimit::commands);
        com.whileytrue.hivecraft.world.RemovedBlocks.register(); // no CC lectern, no command computer, no QIO
        NeoForge.EVENT_BUS.addListener(FirstStart::tick);
        NeoForge.EVENT_BUS.addListener(CommandVotes::tick);
        NeoForge.EVENT_BUS.addListener(CommandVotes::commands);
        NeoForge.EVENT_BUS.addListener(HostCommands::joined);
        NeoForge.EVENT_BUS.addListener(HostCommands::typed);
        NeoForge.EVENT_BUS.addListener(MapPull::tick);
        NeoForge.EVENT_BUS.addListener(MapPull::left);
        NeoForge.EVENT_BUS.addListener(com.whileytrue.hivecraft.world.AppWaypoints::left);
        NeoForge.EVENT_BUS.addListener(MapPull::commands);
        NeoForge.EVENT_BUS.addListener(TrespassLimit::tick);
        NeoForge.EVENT_BUS.addListener(TrespassLimit::pickingUp);
        NeoForge.EVENT_BUS.addListener(TrespassLimit::left);
        NeoForge.EVENT_BUS.addListener(TrespassLimit::joined);
    }
}

package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.chest.TeamChest;
import com.whileytrue.hivecraft.chest.TeamChestBlockEntity;
import com.whileytrue.hivecraft.net.HoldPayload;
import com.whileytrue.hivecraft.net.HudPayload;
import com.whileytrue.hivecraft.potion.Trespass;
import com.whileytrue.hivecraft.world.SetupRestart;
import com.whileytrue.hivecraft.world.WorldRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.commands.PublishCommand;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client's half of the mod: it only exists where there is a screen. */
@Mod(value = HiveCraft.ID, dist = Dist.CLIENT)
public class HiveCraftClient {
    /** The entries of the game's Options screen that HiveCraft takes off, by the key of their words.
     *  Online holds Realms news and whether servers may list your name; neither applies here. */
    private static final String[] UNNEEDED_OPTIONS = {"options.online", "options.telemetry"};
    private static final String CREDITS = "options.credits_and_attribution";
    /** Whether the world being played has been opened to other players, or could not be: tried once. */
    private static boolean openingTried;

    public HiveCraftClient(IEventBus modBus) {
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "counters"), HudCounters::render));
        // a team chest's trim is its team's colour, and gold in the hand, where it is no team's yet
        modBus.addListener((RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, tint) ->
                tint != 0 ? -1 : level != null && pos != null && level.getBlockEntity(pos) instanceof TeamChestBlockEntity chest
                        ? chest.colour() : TeamChestBlockEntity.GOLD, TeamChest.BLOCK.get()));
        modBus.addListener((RegisterColorHandlersEvent.Item event) -> event.register((stack, tint) ->
                tint != 0 ? -1 : 0xFF000000 | TeamChestBlockEntity.GOLD, TeamChest.ITEM.get()));
        // the Potion of Trespass is the game's own bottle, filled with its own purple
        modBus.addListener((RegisterColorHandlersEvent.Item event) -> event.register((stack, tint) ->
                tint != 0 ? -1 : 0xFF000000 | Trespass.COLOUR, Trespass.ITEM.get()));
        // the counters are a world's: none is left on the screen for the next one
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            HudPayload.setLatest(HudPayload.NOTHING);
            HoldPayload.setLatest(null);
            openingTried = false;
        });
        NeoForge.EVENT_BUS.addListener(HiveCraftClient::openToPlayers);
        SetupRestart.reopen = HiveCraftClient::reopen; // a world hosted here restarts to take a setup changed in the app
        NeoForge.EVENT_BUS.addListener(WaypointShower::tick); // the waypoints set in the app, shown in JourneyMap
        NeoForge.EVENT_BUS.addListener(MapSender::tick); // the server asks for this player's map, and it is sent
        Viewfinder.register(modBus); // a camera in the hand opens its viewfinder, and photos go to the server
        NeoForge.EVENT_BUS.addListener(HiveCraftClient::replaceScreens);
        NeoForge.EVENT_BUS.addListener(HiveCraftClient::changeOptions);
        NeoForge.EVENT_BUS.addListener(HiveCraftClient::arrangeOptions);
        NeoForge.EVENT_BUS.addListener(HiveCraftClient::holdDistances);
    }

    /** Wherever the game is about to show its own title screen or its own create-world screen, ours is
     *  shown instead. The create-world screen is kept behind ours: it still does the creating. */
    private static void replaceScreens(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof TitleScreen) {
            event.setNewScreen(new HiveTitleScreen());
        } else if (event.getNewScreen() instanceof CreateWorldScreen vanilla) {
            event.setNewScreen(new HostGameScreen(vanilla));
        }
    }

    /** Takes the unneeded entries off the game's Options screen. */
    private static void changeOptions(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof OptionsScreen)) return;
        for (GuiEventListener widget : event.getListenersList().toArray(new GuiEventListener[0])) {
            if (widget instanceof Button button && isOneOf(button.getMessage(), UNNEEDED_OPTIONS)) {
                event.removeListener(widget);
            }
        }
    }

    /** Tidies the two rows that taking entries off leaves with one widget each. With Telemetry Data gone,
     *  Credits is alone in its row and moves to the middle. With Online gone, so does the field of view
     *  slider that sat beside it; in a single-player world the difficulty sits where Online was, and that
     *  row is left as it is. Done as the screen is drawn because the game lays its own widgets out again
     *  on every resize. */
    private static void arrangeOptions(ScreenEvent.Render.Pre event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof OptionsScreen)) return;
        Minecraft minecraft = Minecraft.getInstance();
        boolean difficultyShown = minecraft.level != null && minecraft.hasSingleplayerServer();
        Button credits = null;
        AbstractSliderButton fieldOfView = null;
        for (GuiEventListener widget : screen.children()) {
            if (widget instanceof Button button && isOneOf(button.getMessage(), CREDITS)) credits = button;
            if (widget instanceof AbstractSliderButton slider && fieldOfView == null) fieldOfView = slider;
        }
        if (credits != null) {
            credits.setX((screen.width - credits.getWidth()) / 2);
        }
        if (fieldOfView != null && !difficultyShown) {
            fieldOfView.setX((screen.width - fieldOfView.getWidth()) / 2);
        }
    }

    /** While a player's own game is the server, the world's distances are whatever their video settings
     *  say. A world set up on the Host Game screen has a simulation distance of its own, changed only in
     *  the app (world/LiveSettings), so the video setting is put back whenever it strays. A view distance
     *  set there is put into the video settings once, and is the host's to move from there. */
    private static void holdDistances(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.hasSingleplayerServer()) return;
        int simulation = WorldRules.simulationDistance();
        if (simulation > 0 && minecraft.options.simulationDistance().get() != simulation) {
            minecraft.options.simulationDistance().set(simulation);
        }
        int view = WorldRules.takeViewChange();
        if (view > 0) {
            minecraft.options.renderDistance().set(view);
            minecraft.options.save();
        }
    }

    /** Every game is a multiplayer game. A world set up on the Host Game screen is opened to other players
     *  as soon as its host is in it, on the port chosen on the setup summary, as the game's own Open to LAN
     *  would open it: with that done the game menu no longer offers Open to LAN, and no longer stops the
     *  world while it is up. Commands stay as the world has them. If the port is taken the host is told,
     *  and Open to LAN is still there to pick another. */
    private static void openToPlayers(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        int port = WorldRules.hostPort();
        if (openingTried || port == 0 || minecraft.player == null || !minecraft.hasSingleplayerServer()) return;
        openingTried = true;
        if (minecraft.getSingleplayerServer().isPublished()) return;
        boolean opened = minecraft.getSingleplayerServer().publishServer(null, false, port);
        minecraft.gui.getChat().addMessage(opened ? PublishCommand.getSuccessMessage(port) : Component.translatable("hivecraft.port.taken", port));
    }

    /** Leaves the world this game is hosting and opens it again, as the host would by hand: it takes the
     *  app's setup as it starts (SetupSync), and is opened to the other players again once the host is back
     *  in it (openToPlayers). Asked for from the server's thread (SetupRestart); done on the game's own. If
     *  the world cannot be opened again the host is left at the title screen. */
    private static void reopen(String folder) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.level == null || !minecraft.hasSingleplayerServer()) return;
            minecraft.level.disconnect();
            minecraft.disconnect(new GenericMessageScreen(Component.translatable("hivecraft.restart.now")));
            minecraft.createWorldOpenFlows().openWorld(folder, () -> minecraft.setScreen(new TitleScreen()));
        });
    }

    private static boolean isOneOf(Component message, String... keys) {
        if (!(message.getContents() instanceof TranslatableContents words)) return false;
        for (String key : keys) {
            if (key.equals(words.getKey())) return true;
        }
        return false;
    }
}

package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.world.AppLink;
import com.whileytrue.hivecraft.world.HostSettings;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.LevelSummary;

/**
 * Host Game: carrying on with a world, or creating a new one. HiveCraft's screen in place of the game's
 * Create New World.
 *
 * Nothing about a game is chosen here. A game is set up in the HiveCraft app, on its Set up game page, and
 * nowhere else: this screen asks only for the app's pairing key, fetches the setup the host saved there
 * (AppLink.setup), and shows it to be read before the world is created from it
 * (SetupSummaryScreen). To change the setup the host changes it in the app and fetches it again. So no
 * world is made without the app running, and a PC and a server that runs on its own are set up the same
 * way (ServerSetup).
 *
 * One page, top to bottom: the newest few worlds to carry on with and a way to the game's full list (only
 * when there are worlds already); then the app's pairing key, and a button that opens the app's Set up
 * game page in the browser. Where the app answers is not asked: it is in the mod's settings file
 * (HiveConfig.appAddress), and the title screen lets no one in here until the app answers there. New Game from App at the bottom does the asking, and the line
 * under the boxes says what the app answered.
 *
 * The game's own screen is kept behind this one and still does the work: the setup's name, difficulty and
 * seed are written into its state and it is asked to create, so worlds are made exactly the way the game
 * makes them. Fixed, and so in no setup: survival, generated structures on, no bonus chest, the default
 * world type, no experiments, no data packs, the game's other game rules.
 */
public class HostGameScreen extends Screen {
    private static final int WIDE = SettingsList.WIDE;
    private static final int HALF = SettingsList.HALF;
    private static final int LABEL = 100;
    private static final int WORLDS_SHOWN = 3;
    private static final DateTimeFormatter LAST_PLAYED = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());
    private static final String SAID = "hivecraft.host.new.said.";

    // typed once and kept while the game is open: the host comes back here from the summary and the app
    private static String appKey = "";

    private final CreateWorldScreen vanilla;
    private final WorldCreationUiState state;
    private final List<LevelSummary> worlds;
    private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private SettingsList list;
    private Button forward;
    private StringWidget said; // under the boxes: what the app answered
    private Component saidWords = Component.empty();
    private Tooltip saidMore;
    private boolean asking;
    private boolean vanillaReady;

    public HostGameScreen(CreateWorldScreen vanilla) {
        super(Component.translatable("hivecraft.host.title"));
        this.vanilla = vanilla;
        this.state = vanilla.getUiState();
        this.worlds = findWorlds();
    }

    /** The worlds already in this game, newest first. None if they cannot be read: they are then left out. */
    private static List<LevelSummary> findWorlds() {
        try {
            var source = Minecraft.getInstance().getLevelSource();
            List<LevelSummary> found = new ArrayList<>(source.loadLevelSummaries(source.findLevelCandidates()).join());
            found.sort(null);
            return found;
        } catch (Exception e) {
            return List.of();
        }
    }

    @Override
    protected void init() {
        if (!this.vanillaReady) {
            // the game's screen is never shown, but it has to know the game before it can create a world
            this.vanilla.init(this.minecraft, this.width, this.height);
            this.vanillaReady = true;
        }
        this.layout = new HeaderAndFooterLayout(this); // init runs again on a resize
        this.layout.addTitleHeader(this.title, this.font);
        this.list = this.layout.addToContents(new SettingsList(this.minecraft));

        if (!this.worlds.isEmpty()) {
            this.list.heading(Component.translatable("hivecraft.host.head.load"));
            for (LevelSummary world : this.worlds.subList(0, Math.min(WORLDS_SHOWN, this.worlds.size()))) {
                Component label = Component.translatable("hivecraft.host.load.world", world.getLevelName(), LAST_PLAYED.format(Instant.ofEpochMilli(world.getLastPlayed())));
                Button button = this.list.add(Button.builder(label, pressed -> this.load(world)).width(WIDE).tooltip(Tooltip.create(world.getInfo())).build());
                button.active = world.primaryActionActive();
            }
            // the game's own list: every world, and renaming, deleting and the rest
            this.list.add(Button.builder(Component.translatable("hivecraft.host.load.all"),
                    pressed -> this.minecraft.setScreen(new SelectWorldScreen(this))).width(HALF).build());
        }

        this.list.heading(Component.translatable("hivecraft.host.head.new"));
        this.list.text(Component.translatable("hivecraft.host.new.note"));
        EditBox key = this.box("hivecraft.network.key", appKey, 40, typed -> appKey = typed);
        key.setHint(Component.translatable("hivecraft.network.key.hint").withStyle(ChatFormatting.DARK_GRAY));
        this.list.add(Button.builder(Component.translatable("hivecraft.host.new.open"), pressed -> this.openApp())
                .width(HALF).tooltip(Tooltip.create(Component.translatable("hivecraft.host.new.open.info"))).build());
        this.said = this.list.text(this.saidWords);
        this.said.setTooltip(this.saidMore);

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        this.forward = footer.addChild(Button.builder(Component.translatable("hivecraft.host.new"), button -> this.fetch()).build());
        footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose()).build());
        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    /** A row of the list: the words for a box on the left, the box on the right. */
    private EditBox box(String key, String value, int longest, Consumer<String> typed) {
        Component label = Component.translatable(key);
        EditBox box = new EditBox(this.font, WIDE - LABEL - 10 - 2, 20, label);
        box.setMaxLength(longest);
        box.setValue(value);
        box.setTooltip(Tooltip.create(Component.translatable(key + ".info")));
        box.setResponder(now -> {
            typed.accept(now);
            this.say(Component.empty(), null); // what the app answered was about the address and the key as they were
        });
        this.list.add(new StringWidget(LABEL, 20, label, this.font).alignLeft(), box);
        return box;
    }

    @Override
    protected void setInitialFocus() {
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        if (this.list != null) this.list.updateSize(this.width, this.layout);
    }

    @Override
    public void tick() {
        super.tick();
        boolean keyed = !appKey.isBlank();
        this.forward.active = keyed && !this.asking;
        this.forward.setTooltip(keyed ? null : Tooltip.create(Component.translatable("hivecraft.host.new.keyless")));
    }

    private void say(Component words, String moreKey) {
        this.saidWords = words;
        this.saidMore = moreKey == null ? null : Tooltip.create(Component.translatable(moreKey));
        if (this.said != null) {
            this.said.setMessage(words);
            this.said.setTooltip(this.saidMore);
        }
    }

    private void problem(String name, String moreKey) {
        this.say(Component.translatable(SAID + name).withStyle(ChatFormatting.RED), moreKey);
    }

    /** Opens the app's Set up game page in the host's browser. */
    private void openApp() {
        URI page = AppLink.page(HiveConfig.appAddress(), "/setup");
        if (page == null) this.problem("invalid", "hivecraft.network.test.invalid.info");
        else Util.getPlatform().openUri(page);
    }

    /** Asks the app whether it is well, takes the key and has no world yet, and then for the setup saved
     *  in it. With a setup in hand the host is shown it, and creates the world from there. Nothing is
     *  paired by asking. */
    private void fetch() {
        String address = HiveConfig.appAddress();
        String key = appKey;
        this.asking = true;
        this.say(Component.translatable(SAID + "asking").withStyle(ChatFormatting.GRAY), null);
        AppLink.ask(address, key)
                .thenCompose(answer -> answer == AppLink.Answer.READY ? AppLink.setup(address, key)
                        : CompletableFuture.completedFuture(new AppLink.Loaded(answer, null)))
                .thenAccept(loaded -> this.minecraft.execute(() -> {
                    this.asking = false;
                    // the host has left, or the key has changed since
                    if (this.minecraft.screen != this || !key.equals(appKey)) return;
                    if (loaded.answer() != AppLink.Answer.READY) {
                        String name = loaded.answer().name().toLowerCase(Locale.ROOT);
                        this.problem(name, "hivecraft.network.test." + name + ".info");
                    } else if (loaded.setup() == null) {
                        this.problem("none", "hivecraft.host.new.said.none.info");
                    } else {
                        AppSetup setup;
                        try {
                            setup = AppSetup.read(loaded.setup());
                        } catch (RuntimeException e) { // a setup this game cannot read
                            this.problem("unreadable", null);
                            return;
                        }
                        this.say(Component.empty(), null);
                        this.state.setName(setup.name().isBlank() ? I18n.get("hivecraft.host.world.name.first") : setup.name());
                        this.state.setDifficulty(setup.difficulty());
                        this.state.setSeed(setup.seed());
                        this.minecraft.setScreen(new SetupSummaryScreen(this, setup, () -> this.create(setup)));
                    }
                }));
    }

    /** Sets everything no setup says, hands over what the game has no setting for, and has the game's own
     *  screen create the world. */
    private void create(AppSetup setup) {
        this.state.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
        this.state.setAllowCommands(false); // the game's own commands stay off; a vote is ours to run
        this.state.setGenerateStructures(true);
        this.state.setBonusChest(false);
        GameRules rules = this.state.getGameRules();
        rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(setup.sleepingPercent(), null);
        rules.getRule(GameRules.RULE_DOINSOMNIA).set(setup.insomniaDays() > 0, null);
        // while the host's own game is the server, the view distance is the host's own video setting; the
        // simulation distance is too, and HiveCraftClient holds it to the world's once the world is running
        this.minecraft.options.renderDistance().set(setup.viewDistance());
        this.minecraft.options.save();
        HostSettings.setPending(new HostSettings(this.state.getTargetFolder(), setup.starvingKills(), setup.afkStarves(), setup.afkSeconds(), setup.insomniaDays(),
                setup.simulationDistance(), "", appKey, setup.json(), Map.of())); // no address: the world goes by the settings file
        this.vanilla.onCreate();
    }

    private void load(LevelSummary world) {
        this.minecraft.createWorldOpenFlows().openWorld(world.getLevelId(), () -> this.minecraft.setScreen(this));
    }

    @Override
    public void onClose() {
        this.vanilla.popScreen(); // back to where the game's screen was opened from, as its own Cancel does
    }
}

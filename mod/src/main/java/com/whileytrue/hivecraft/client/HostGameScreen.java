package com.whileytrue.hivecraft.client;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import net.minecraft.client.resources.language.I18n;
import com.mojang.blaze3d.systems.RenderSystem;
import com.whileytrue.hivecraft.world.AppLink;
import com.whileytrue.hivecraft.world.HostSettings;
import com.whileytrue.hivecraft.world.Num;
import com.whileytrue.hivecraft.world.StartingResources;
import com.whileytrue.hivecraft.world.SystemSettings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.tabs.GridLayoutTab;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.layouts.CommonLayouts;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.LevelSummary;

/**
 * Host Game: carrying on with a world, or setting up a new one. HiveCraft's screen in place of the game's
 * Create New World.
 *
 * The game's own screen is kept behind this one and still does the work. Ours writes the host's choices
 * into its state and then asks it to create, so worlds are made exactly the way the game makes them.
 *
 * The pages, left to right. The host is walked through them: the button at the bottom is Next Page until
 * the last one, where it is Create World.
 *
 *   Load         only when there are worlds already, and then the page shown first: the newest few, and a
 *                way to the game's full list
 *   Config       what this computer was tested as, and the settings that cost the most: view distance,
 *                simulation distance, how many hives, active chunks, active citizens, pregeneration,
 *                computers, what a team may have (computers, turtles, scanners and their scans,
 *                chunk-loading turtles), the app's limits and its websockets'. A padlock to the right of a setting says it
 *                cannot be changed once the game has started (SystemSettings.LOCKED): the number of hives,
 *                the scanners' cooldowns and radii, and chunk-loading turtles. The rest the host may change
 *                while the world runs (GameSettingsScreen). A bar along the bottom predicts what the
 *                settings will cost
 *   System       backups, map pulls and downtime: nothing here is rated for what it costs
 *   Teams        team 1 to team 5 and how many of them are in the game (one always, one to a hive), who
 *                may join and where they go, spectators, and what becomes of a defeated team
 *   Network      the port other players join on, each team's API address and a test that it answers
 *   World        the game (name, difficulty, starving, commands), the world (seed, starting resources,
 *                phantoms, sleeping), lives, spawning and the forfeit
 *   Win          the ways to win and the time limit, greyed out until they are built; whether allied teams
 *                may win together, and if not how joint winners are settled; what happens after a win
 *   Hive         the hive's own limits, its turtles, and how fast the threat grows; then the colony's
 *                citizens, land, raids and defence: suggestions only so far, every one greyed out and
 *                none of them recorded. How many citizens a colony may have at work is not here: it
 *                costs the server, and is on Config
 *
 * Create World always shows the whole setup first (SetupSummaryScreen). The last choice is made there:
 * the player start type.
 *
 * The teams are fixed rows, team 1 to team 5, on Teams and on Network alike: the ones not in the game are
 * greyed out and keep what was set on them.
 *
 * Fixed, and so not shown: survival, generated structures on, no bonus chest, the default world type, no
 * experiments, no data packs, the game's other game rules.
 */
public class HostGameScreen extends Screen {
    private static final Component NEXT = Component.translatable("hivecraft.host.next");
    private static final Component CREATE = Component.translatable("hivecraft.host.create");
    private static final int COLUMN_WIDTH = 210;
    private static final int WIDE = 310;
    private static final int HALF = 150;
    private static final int WORLDS_SHOWN = 4;
    private static final DateTimeFormatter LAST_PLAYED = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());
    private static final int LONGEST_INSOMNIA = 20; // one step past this on the slider is Never
    private static final int LONGEST_GAME = 200; // in-game days
    private static final int PORT_BOX = 60;
    private static final int LOOK_EVERY = 20; // ticks between looking whether the port is still free
    private static final Component TEST = Component.translatable("hivecraft.network.test");
    private static final Component LOAD = Component.translatable("hivecraft.network.load");
    private static final Component TESTING = Component.translatable("hivecraft.network.test.asking");
    private static final int IMPACT_BAR = 16; // the height of the bar along the bottom of Config
    static final int[] IMPACT_COLOURS = {0x55FF55, 0xFFFF55, 0xFFAA00, 0xFF5555}; // Low, Moderate, High, Ultra-High

    private static CreateWorldScreen choicesFor;
    private static HostChoices shared;

    private final CreateWorldScreen vanilla;
    private final WorldCreationUiState state;
    private final HostChoices choices;
    private final List<LevelSummary> worlds;
    private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final TabManager tabManager = new TabManager(this::addRenderableWidget, this::removeWidget);
    private final List<Tab> pages = new ArrayList<>();
    private final List<IntSlider> sliders = new ArrayList<>();
    /** What has to be looked at again every tick: words that count something set elsewhere, and the rows
     *  greyed out for the teams not in the game. */
    private final List<Runnable> refresh = new ArrayList<>();
    private IntSlider hivesSlider; // Hives on Config and Teams on Teams push each other: one hive to a team
    private IntSlider teamsSlider;
    private int ticks;
    private Component loadSaid; // what Load from App came to, for the button on the page rebuilt after it
    private StringWidget testLine; // under the Network page's Test button: that there is no key yet
    private TabNavigationBar tabs;
    private SettingsList.Page performancePage;
    private Button forward;
    private boolean vanillaReady;

    public HostGameScreen(CreateWorldScreen vanilla) {
        super(Component.translatable("hivecraft.host.title"));
        this.vanilla = vanilla;
        this.state = vanilla.getUiState();
        if (choicesFor != vanilla) {
            choicesFor = vanilla;
            shared = new HostChoices();
            // the game's own first name is "New World", which on the Load page reads as a button that makes one
            if (this.state.getName().equals(I18n.get("selectWorld.newWorld"))) this.state.setName(I18n.get("hivecraft.host.world.name.first"));
        }
        this.choices = shared;
        this.worlds = findWorlds();
        if (this.state.getDifficulty() == Difficulty.PEACEFUL) this.state.setDifficulty(Difficulty.NORMAL);
    }

    /** The worlds already in this game, newest first. None if they cannot be read: Load is then left out. */
    private static List<LevelSummary> findWorlds() {
        try {
            var source = net.minecraft.client.Minecraft.getInstance().getLevelSource();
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
        this.layout = new HeaderAndFooterLayout(this); // init runs again whenever the pages have to be redrawn
        this.pages.clear();
        this.sliders.clear();
        this.refresh.clear();
        if (!this.worlds.isEmpty()) this.pages.add(new LoadTab());
        this.performancePage = this.performancePage();
        this.pages.add(this.performancePage);
        this.pages.add(this.systemPage());
        this.pages.add(this.teamsPage());
        this.pages.add(this.networkPage());
        this.pages.add(this.worldPage());
        this.pages.add(this.winPage());
        this.pages.add(this.hivePage());
        this.tabs = TabNavigationBar.builder(this.tabManager, this.width).addTabs(this.pages.toArray(new Tab[0])).build();
        this.addRenderableWidget(this.tabs);

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        this.forward = footer.addChild(Button.builder(NEXT, button -> this.forward()).build());
        footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose()).build());
        this.layout.visitWidgets(widget -> {
            widget.setTabOrderGroup(1);
            this.addRenderableWidget(widget);
        });
        // Load first when there is something to load, else the first page of the setup; and the page the
        // host was on when the screen is rebuilt (a resize, or coming back from the summary)
        this.tabs.selectTab(Mth.clamp(this.choices.page, 0, this.pages.size() - 1), false);
        this.repositionElements();
        // a page redrawn stays as far down as it was
        for (int index = 0; index < this.pages.size(); index++) {
            if (this.pages.get(index) instanceof SettingsList.Page page) page.list.setScrollAmount(this.choices.scrolled.getOrDefault(index, 0.0));
        }
    }

    /** Shows this screen again with its pages redrawn. The game does not rebuild a screen it comes back to,
     *  and what the team and whitelist screens changed has to appear. */
    void reopen() {
        this.minecraft.setScreen(this);
        this.rebuildWidgets();
    }

    @Override
    protected void setInitialFocus() {
    }

    @Override
    public void repositionElements() {
        if (this.tabs == null) return;
        this.tabs.setWidth(this.width);
        this.tabs.arrangeElements();
        int top = this.tabs.getRectangle().bottom();
        this.tabManager.setTabArea(new ScreenRectangle(0, top, this.width, this.height - this.layout.getFooterHeight() - top));
        this.layout.setHeaderHeight(top);
        this.layout.arrangeElements();
    }

    @Override
    public void tick() {
        super.tick();
        this.choices.page = this.pages.indexOf(this.tabManager.getCurrentTab());
        if (this.tabManager.getCurrentTab() instanceof SettingsList.Page page) this.choices.scrolled.put(this.choices.page, page.list.getScrollAmount());
        this.forward.setMessage(this.onLastPage() ? CREATE : NEXT);
        // a world has a name: without one there is no going on to create it
        boolean nameless = this.onLastPage() && this.state.getName().isBlank();
        this.forward.active = !nameless;
        this.forward.setTooltip(nameless ? tip("hivecraft.host.world.name.blank") : null);
        this.sliders.forEach(IntSlider::updateMessage); // their examples count the players set on Teams
        this.refresh.forEach(Runnable::run);
        this.ticks++;
    }

    private boolean onLastPage() {
        return this.pages.indexOf(this.tabManager.getCurrentTab()) >= this.pages.size() - 1;
    }

    /** The button at the bottom: on to the next page, and on the last page, create. */
    private void forward() {
        if (!this.onLastPage()) {
            this.tabs.selectTab(this.pages.indexOf(this.tabManager.getCurrentTab()) + 1, true);
        } else if (!this.state.getName().isBlank()) {
            this.minecraft.setScreen(new SetupSummaryScreen(this, this.choices, () -> this.choices.toJson(this.state), this::create));
        }
    }

    /** Sets everything the host is not asked about, hands over what the game has no setting for, and has
     *  the game's own screen create the world. */
    private void create() {
        this.state.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
        this.state.setAllowCommands(false); // the game's own commands stay off; a vote is ours to run
        this.state.setGenerateStructures(true);
        this.state.setBonusChest(false);
        GameRules rules = this.state.getGameRules();
        rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(this.choices.sleepingPercent, null);
        rules.getRule(GameRules.RULE_DOINSOMNIA).set(this.choices.insomniaDays > 0, null);
        // while the host's own game is the server, the view distance is the host's own video setting; the
        // simulation distance is too, and HiveCraftClient holds it to the world's once the world is running
        this.minecraft.options.renderDistance().set(this.choices.viewDistance);
        this.minecraft.options.save();
        Map<String, Path> files = new HashMap<>();
        for (int index = 0; index < this.choices.teamCount; index++) {
            HostChoices.Team team = this.choices.teams.get(index);
            if (team.flag != null) files.put(HostChoices.teamFolder(index) + "/flag.png", team.flag);
            if (team.anthem != null) files.put(HostChoices.teamFolder(index) + "/anthem.ogg", team.anthem);
        }
        if (this.choices.defeated == HostChoices.Defeated.DEFEATED_TEAM) {
            HostChoices.Team fallen = this.choices.defeatedTeam;
            if (fallen.flag != null) files.put(HostChoices.DEFEATED_FOLDER + "/flag.png", fallen.flag);
            if (fallen.anthem != null) files.put(HostChoices.DEFEATED_FOLDER + "/anthem.ogg", fallen.anthem);
        }
        HostSettings.setPending(new HostSettings(this.state.getTargetFolder(), this.choices.starvingKills, this.choices.insomniaDays,
                this.choices.simulationDistance, this.choices.app, this.choices.appKey, this.choices.toJson(this.state), files));
        this.vanilla.onCreate();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        return this.tabs.keyPressed(key) || super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        this.vanilla.popScreen(); // back to where the game's screen was opened from, as its own Cancel does
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        RenderSystem.enableBlend();
        graphics.blit(Screen.FOOTER_SEPARATOR, 0, this.height - this.layout.getFooterHeight() - 2, 0.0F, 0.0F, this.width, 2, 32, 2);
        RenderSystem.disableBlend();
        if (this.tabManager.getCurrentTab() == this.performancePage) this.renderImpact(graphics);
    }

    /** The bar along the bottom of Config: what the settings as they stand are predicted to cost a full
     *  game, and on the right, in a colour, how heavy that is for this computer. */
    private void renderImpact(GuiGraphics graphics) {
        HostChoices.Impact impact = this.choices.impact();
        int top = this.height - this.layout.getFooterHeight() - 2 - IMPACT_BAR;
        graphics.fill(0, top, this.width, top + IMPACT_BAR, 0xA0000000);
        graphics.drawString(this.font, Component.translatable("hivecraft.host.impact", String.format(Locale.ROOT, "%,d", impact.tickingChunks()),
                impact.tickPercent(), impact.ticksPerSecond(), String.format(Locale.ROOT, "%.1f", impact.memoryGb()), this.choices.system.gameGb()), 6, top + 4, 0xC0C0C0);
        Component level = Component.translatable("hivecraft.host.impact.level", Component.translatable("hivecraft.host.impact." + impact.level()));
        graphics.drawString(this.font, level, this.width - 6 - this.font.width(level), top + 4, IMPACT_COLOURS[impact.level()]);
    }

    @Override
    protected void renderMenuBackground(GuiGraphics graphics) {
        graphics.blit(CreateWorldScreen.TAB_HEADER_BACKGROUND, 0, 0, 0.0F, 0.0F, this.width, this.layout.getHeaderHeight(), 16, 16);
        this.renderMenuBackground(graphics, 0, this.layout.getHeaderHeight(), this.width, this.height);
    }

    static Tooltip tip(String key) {
        return Tooltip.create(Component.translatable(key));
    }

    private class LoadTab extends GridLayoutTab {
        LoadTab() {
            super(Component.translatable("hivecraft.host.tab.load"));
            GridLayout.RowHelper rows = this.layout.rowSpacing(8).createRowHelper(1);
            rows.addChild(new MultiLineTextWidget(Component.translatable("hivecraft.host.load.heading"), HostGameScreen.this.font)
                    .setMaxWidth(310).setCentered(true), rows.newCellSettings().alignHorizontallyCenter());
            for (LevelSummary world : HostGameScreen.this.worlds.subList(0, Math.min(WORLDS_SHOWN, HostGameScreen.this.worlds.size()))) {
                Component label = Component.translatable("hivecraft.host.load.world", world.getLevelName(), LAST_PLAYED.format(Instant.ofEpochMilli(world.getLastPlayed())));
                Button button = rows.addChild(Button.builder(label, pressed -> HostGameScreen.this.load(world))
                        .width(310)
                        .tooltip(Tooltip.create(world.getInfo()))
                        .build());
                button.active = world.primaryActionActive();
            }
            // the game's own list: every world, and renaming, deleting and the rest
            rows.addChild(Button.builder(Component.translatable("hivecraft.host.load.all"),
                    pressed -> HostGameScreen.this.minecraft.setScreen(new SelectWorldScreen(HostGameScreen.this))).width(150).build(),
                    rows.newCellSettings().alignHorizontallyCenter());
        }
    }

    private void load(LevelSummary world) {
        this.minecraft.createWorldOpenFlows().openWorld(world.getLevelId(), () -> this.minecraft.setScreen(this));
    }

    /** A row across the middle of a page, whatever its width. */
    private static <T extends LayoutElement> T centred(GridLayout.RowHelper rows, T element) {
        return rows.addChild(element, rows.newCellSettings().alignHorizontallyCenter());
    }

    /** A button that steps through the values of an enum, worded from keyPrefix + the value's name. */
    private static <E extends Enum<E>> CycleButton<E> choice(int width, String key, E[] values, E current, Consumer<E> chosen) {
        return CycleButton.<E>builder(value -> Component.translatable(key + "." + value.name().toLowerCase(Locale.ROOT)))
                .withValues(values)
                .withInitialValue(current)
                .withTooltip(value -> tip(key + ".info"))
                .create(0, 0, width, 20, Component.translatable(key), (button, value) -> chosen.accept(value));
    }

    private static CycleButton<Boolean> onOff(int width, String key, boolean current, Consumer<Boolean> chosen) {
        return CycleButton.onOffBuilder(current)
                .withTooltip(value -> tip(key + ".info"))
                .create(0, 0, width, 20, Component.translatable(key), (button, value) -> chosen.accept(value));
    }

    private IntSlider slider(int width, int lowest, int highest, int start, IntFunction<Component> words, IntConsumer changed, String tooltipKey) {
        IntSlider slider = new IntSlider(width, lowest, highest, start, words, changed, Component.translatable(tooltipKey));
        this.sliders.add(slider);
        return slider;
    }

    /** A slider for one of the numbered settings, as wide as a row. */
    private IntSlider slider(Num setting) {
        HostChoices choices = this.choices;
        int steps = (setting.max() - setting.min()) / setting.step();
        return this.slider(WIDE, 0, steps, (choices.get(setting) - setting.min()) / setting.step(), step -> {
            int value = setting.min() + step * setting.step();
            if (setting.zeroOff() && value == 0) return Component.translatable("hivecraft.set." + setting.id() + ".off");
            if (setting == HostChoices.PREGENERATION) { // with what it comes to: the chunks, and about how long
                return Component.translatable("hivecraft.set." + setting.id(), HostChoices.shown(setting, value),
                        String.format(Locale.ROOT, "%,d", choices.pregenerationChunks(value)), choices.pregenerationTime(value));
            }
            return Component.translatable("hivecraft.set." + setting.id(), HostChoices.shown(setting, value));
        }, step -> choices.set(setting, setting.min() + step * setting.step()), "hivecraft.set." + setting.id() + ".info");
    }

    /** A slider for a time of day, in half hours. */
    private IntSlider clock(String key, int start, IntConsumer changed) {
        return this.slider(WIDE, 0, 47, start, halfHours -> Component.translatable(key, HostChoices.clock(halfHours)), changed, key + ".info");
    }

    /** A button for something still to come: there, and greyed out. */
    private static Button toCome(int width, String key, String tooltipKey) {
        Button button = Button.builder(Component.translatable(key), pressed -> { }).width(width).tooltip(tip(tooltipKey)).build();
        button.active = false;
        return button;
    }

    private EditBox box(SettingsList list, String labelKey, String value, Consumer<String> changed) {
        list.text(Component.translatable(labelKey));
        EditBox box = new EditBox(this.font, WIDE - 2, 20, Component.translatable(labelKey));
        box.setValue(value);
        box.setResponder(changed);
        return list.add(box);
    }

    private SettingsList.Page performancePage() {
        // the impact bar sits under the list, above the buttons
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.performance"), this.minecraft, IMPACT_BAR);
        SettingsList list = page.list;
        HostChoices choices = this.choices;
        SystemTest test = choices.system;

        list.spaceAbove(12); // half a row
        list.text(Component.translatable("hivecraft.host.system.computer", test.threads(), test.memoryGb() > 0 ? test.memoryGb() : "?"));
        list.text(Component.translatable("hivecraft.host.system.game", test.gameGb()));
        list.text(Component.translatable("hivecraft.host.system.graphics", test.graphics()));
        list.add(Button.builder(Component.translatable("hivecraft.host.system.retest"), button -> {
                    choices.retest();
                    this.rebuildWidgets();
                }).width(HALF).tooltip(tip("hivecraft.host.system.retest.info")).build());
        // until it has been used, the button has a gold border that catches the eye
        Button determine = list.add(Button.builder(Component.translatable("hivecraft.host.system.recommend"), button -> this.minecraft.setScreen(new RecommendScreen(this, choices)))
                .width(WIDE).tooltip(tip("hivecraft.host.system.recommend.info")).build());
        list.glow(determine, () -> choices.recommended == null);
        if (choices.recommended != null) this.recommendedBox(list, choices.recommended);

        // every slider under the heading has its own impact to its left, under "Impact on Server": what
        // it alone is predicted to cost, or a question mark while there is no sum for it. To the right of
        // the ones that cannot be changed once the game has started, a padlock, which says so under the mouse
        list.ratesSliders = true;
        list.impactHeading(list.heading(Component.translatable("hivecraft.host.head.performance")));
        Num view = SystemSettings.VIEW;
        list.impact(list.add(this.slider(WIDE, view.min(), view.max(), choices.viewDistance,
                chunks -> Component.translatable("hivecraft.set.view_distance", chunks), chunks -> choices.viewDistance = chunks, "hivecraft.set.view_distance.info")),
                choices::viewImpact);
        Num simulation = SystemSettings.SIMULATION;
        list.impact(list.add(this.slider(WIDE, simulation.min(), simulation.max(), choices.simulationDistance,
                chunks -> Component.translatable("hivecraft.set.simulation_distance", chunks), chunks -> choices.simulationDistance = chunks, "hivecraft.set.simulation_distance.info")),
                choices::simulationImpact);
        // one hive to a team: with fewer hives than teams, the last teams leave the game
        this.hivesSlider = list.lock(list.add(this.slider(WIDE, 1, SystemSettings.MAX_HIVES, choices.hives,
                hives -> Component.translatable("hivecraft.set.max_hives", hives), hives -> {
                    choices.hives = hives;
                    // too few for the teams that may have one: the last teams leave the game
                    while (choices.hiveTeams() > hives && choices.teamCount > 1) choices.teamCount--;
                    if (this.teamsSlider != null) this.teamsSlider.set(choices.teamCount);
                }, "hivecraft.set.max_hives.info")));
        list.impact(this.hivesSlider, choices::keptLoadedImpact);
        for (Num setting : HostChoices.PERFORMANCE) {
            IntSlider slider = list.add(this.slider(setting));
            if (setting == HostChoices.KEPT_LOADED) list.impact(slider, choices::keptLoadedImpact);
            if (setting == HostChoices.PREGENERATION) {
                list.noImpact(slider); // done before anyone plays: it costs a running game nothing
                // what a pregeneration comes to follows the teams and how they spawn, set on other pages
                this.refresh.add(slider::reword);
            }
        }

        list.heading(Component.translatable("hivecraft.host.head.computers"));
        for (Num setting : HostChoices.COMPUTERS) {
            IntSlider slider = list.add(this.slider(setting));
            if (setting == HostChoices.COMPUTER_MS) list.impact(slider, choices::computerImpact);
            if (SystemSettings.LOCKED.contains(setting)) list.lock(slider);
        }

        // what a team may have of the things that cost the server: none has a sum yet
        list.heading(Component.translatable("hivecraft.host.head.teamLimits"));
        HostChoices.TEAM_LIMITS.forEach(setting -> list.add(this.slider(setting)));
        IntSlider loading = this.slider(HostChoices.TURTLES_LOADING);
        loading.active = choices.chunkTurtles;
        list.lock(list.add(onOff(WIDE, "hivecraft.host.hive.chunkTurtles", choices.chunkTurtles, value -> {
            choices.chunkTurtles = value;
            loading.active = value;
        })));
        list.lock(list.add(loading));

        // what teams may ask of the app, and the live connections they hold open: none has a sum yet, so
        // each shows "?". Written into the setup under network all the same
        list.heading(Component.translatable("hivecraft.host.head.api"));
        HostChoices.API.forEach(setting -> list.add(this.slider(setting)));

        list.heading(Component.translatable("hivecraft.host.head.websockets"));
        HostChoices.WEBSOCKETS.forEach(setting -> list.add(this.slider(setting)));
        return page;
    }

    /** Backups, map pulls and downtime. None is rated: no impact beside them, and no bar along the bottom. */
    private SettingsList.Page systemPage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.system"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        list.heading(Component.translatable("hivecraft.host.head.backups"));
        IntSlider everyHours = this.slider(HostChoices.BACKUP_HOURS);
        // daily backups: so many a day, evenly apart, the first at a time the host picks
        IntSlider firstAt = this.clock("hivecraft.host.system.backupAt", choices.backupAt, halfHours -> choices.backupAt = halfHours);
        List<Integer> perDay = HostChoices.BACKUPS_PER_DAY;
        IntSlider aDay = this.slider(WIDE, 0, perDay.size() - 1, perDay.indexOf(choices.backupsPerDay), step -> perDay.get(step) == 1
                        ? Component.translatable("hivecraft.host.system.backupsPerDay.one")
                        : Component.translatable("hivecraft.host.system.backupsPerDay", perDay.get(step), 24 / perDay.get(step)),
                step -> choices.backupsPerDay = perDay.get(step), "hivecraft.host.system.backupsPerDay.info");
        everyHours.active = choices.backups == HostChoices.Backups.PLAY;
        aDay.active = choices.backups == HostChoices.Backups.DAILY;
        firstAt.active = choices.backups == HostChoices.Backups.DAILY;
        list.add(choice(WIDE, "hivecraft.host.system.backups", HostChoices.Backups.values(), choices.backups, value -> {
            choices.backups = value;
            everyHours.active = value == HostChoices.Backups.PLAY;
            aDay.active = value == HostChoices.Backups.DAILY;
            firstAt.active = value == HostChoices.Backups.DAILY;
        }));
        list.add(everyHours);
        list.add(aDay);
        list.add(firstAt);
        // map pulls, like backups: off, or every so many hours, of play or on the clock
        Num pull = HostChoices.MAP_PULL;
        IntSlider pullHours = this.slider(WIDE, pull.min(), pull.max(), choices.get(pull),
                hours -> Component.translatable(choices.mapPull == HostChoices.MapPull.REAL ? "hivecraft.set.map_pull_hours.real" : "hivecraft.set.map_pull_hours", hours),
                hours -> choices.set(pull, hours), "hivecraft.set.map_pull_hours.info");
        pullHours.active = choices.mapPull != HostChoices.MapPull.OFF;
        list.add(choice(WIDE, "hivecraft.host.system.mapPull", HostChoices.MapPull.values(), choices.mapPull, value -> {
            choices.mapPull = value;
            pullHours.active = value != HostChoices.MapPull.OFF;
            pullHours.reword();
        }));
        list.add(pullHours);

        IntSlider downAt = this.clock("hivecraft.host.system.downtimeAt", choices.downtimeAt, halfHours -> choices.downtimeAt = halfHours);
        IntSlider downFor = this.slider(HostChoices.DOWNTIME_HOURS);
        downAt.active = choices.downtime;
        downFor.active = choices.downtime;
        list.add(onOff(WIDE, "hivecraft.host.system.downtime", choices.downtime, value -> {
            choices.downtime = value;
            downAt.active = value;
            downFor.active = value;
        }));
        list.add(downAt);
        list.add(downFor);
        return page;
    }

    /** Under Determine Recommended Settings, once it has been used: what was recommended, inside a gold
     *  outline, and a button that sets the game up that way. */
    private void recommendedBox(SettingsList list, HostChoices.Recommended to) {
        HostChoices choices = this.choices;
        Component rating = Component.translatable("hivecraft.host.impact." + to.rating()).withStyle(style -> style.withColor(IMPACT_COLOURS[to.rating()]));
        HostChoices.Impact impact = to.impact();
        list.boxStart();
        list.heading(Component.translatable("hivecraft.recommended.title", rating));
        list.text(Component.translatable("hivecraft.recommended.for", to.teams(), to.players(), to.spectators()));
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("hivecraft.recommended.view", to.view()));
        lines.add(Component.translatable("hivecraft.recommended.simulation", to.simulation()));
        lines.add(Component.translatable("hivecraft.recommended.hives", to.hives()));
        to.numbers().forEach((setting, value) -> lines.add(Component.translatable("hivecraft.recommended." + setting.id(), HostChoices.shown(setting, value))));
        for (int index = 0; index < lines.size(); index += 2) {
            list.add(new StringWidget(HALF, 20, lines.get(index), this.font),
                    new StringWidget(HALF, 20, index + 1 < lines.size() ? lines.get(index + 1) : Component.empty(), this.font));
        }
        list.text(Component.translatable("hivecraft.recommended.predicted", impact.tickPercent(), String.format(Locale.ROOT, "%.1f", impact.memoryGb()),
                Component.translatable("hivecraft.host.impact." + impact.level()).withStyle(style -> style.withColor(IMPACT_COLOURS[impact.level()]))));
        list.add(Button.builder(Component.translatable("hivecraft.recommended.use"), button -> {
            choices.useRecommended();
            this.rebuildWidgets();
        }).width(WIDE - 20).tooltip(tip("hivecraft.recommended.use.info")).build());
        list.boxEnd();
    }

    private SettingsList.Page teamsPage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.teams"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        // team 1 to team 5, always: the slider says how many of them are in the game, and the rest are
        // greyed out. A hive to every team that may have one, so more of those than hives is more hives
        StringWidget heading = list.heading(Component.empty());
        this.refresh.add(() -> heading.setMessage(SettingsList.headingWords(
                Component.translatable("hivecraft.host.head.teams", choices.teamCount, choices.hiveTeams(), choices.hives))));
        Runnable roomForHives = () -> {
            if (choices.hives < choices.hiveTeams()) {
                choices.hives = choices.hiveTeams();
                if (this.hivesSlider != null) this.hivesSlider.set(choices.hives);
            }
        };
        this.teamsSlider = list.add(this.slider(WIDE, 1, HostChoices.MAX_TEAMS, choices.teamCount,
                teams -> Component.translatable("hivecraft.host.teams.count", teams), teams -> {
                    choices.teamCount = teams;
                    roomForHives.run();
                }, "hivecraft.host.teams.count.info"));
        for (int index = 0; index < HostChoices.MAX_TEAMS; index++) {
            int slot = index;
            HostChoices.Team team = choices.teams.get(index);
            MutableComponent words = Component.translatable("hivecraft.host.teams.team", index + 1).append(" ")
                    .append(Component.literal("\u25A0 ").withStyle(team.colour)).append(Component.literal(team.name).withStyle(ChatFormatting.WHITE));
            int reserved = HostChoices.names(team.reserved).size();
            if (reserved > 0) words.append(Component.literal("  ").append(Component.translatable("hivecraft.host.teams.reserved", reserved)).withStyle(ChatFormatting.GRAY));
            // beside the row, whether the team may have a hive: a filled hexagon, or an empty one. Pressing
            // it changes it, as the team's own screen does
            Button button = Button.builder(words, pressed -> this.minecraft.setScreen(new TeamScreen(this, choices, team)))
                    .width(WIDE - 30).tooltip(tip("hivecraft.host.teams.team.info")).build();
            Button hive = Button.builder(hiveSymbol(team.hive), pressed -> {
                team.hive = !team.hive;
                pressed.setMessage(hiveSymbol(team.hive));
                pressed.setTooltip(tip(team.hive ? "hivecraft.host.teams.hive.yes" : "hivecraft.host.teams.hive.no"));
                roomForHives.run();
            }).width(20).tooltip(tip(team.hive ? "hivecraft.host.teams.hive.yes" : "hivecraft.host.teams.hive.no")).build();
            list.add(button, hive);
            this.refresh.add(() -> {
                button.active = choices.playing(slot);
                hive.active = choices.playing(slot);
            });
        }
        // the sixth team: where defeated players go, when Their Players below says so. Never a hive
        HostChoices.Team fallen = choices.defeatedTeam;
        Button fallenButton = Button.builder(Component.translatable("hivecraft.host.teams.defeatedTeam").append(" ")
                        .append(Component.literal("\u25A0 ").withStyle(fallen.colour)).append(Component.literal(fallen.name).withStyle(ChatFormatting.WHITE)),
                pressed -> this.minecraft.setScreen(new TeamScreen(this, choices, fallen)))
                .width(WIDE - 30).tooltip(tip("hivecraft.host.teams.defeatedTeam.info")).build();
        Button fallenHive = Button.builder(hiveSymbol(false), pressed -> { }).width(20).tooltip(tip("hivecraft.host.teams.hive.never")).build();
        fallenHive.active = false;
        list.add(fallenButton, fallenHive);
        this.refresh.add(() -> fallenButton.active = choices.defeated == HostChoices.Defeated.DEFEATED_TEAM);

        list.heading(Component.translatable("hivecraft.host.head.players"));
        // players and the spectators who join to watch are set apart from each other; the line under
        // them counts both
        list.add(this.slider(HALF, 1, HostChoices.MOST_PEOPLE, choices.maxPlayers, players -> Component.translatable("hivecraft.host.teams.maxPlayers", players),
                        players -> choices.maxPlayers = players, "hivecraft.host.teams.maxPlayers.info"),
                this.slider(HALF, 1, HostChoices.MOST_PEOPLE, choices.maxPerTeam, players -> Component.translatable("hivecraft.host.teams.perTeam", players),
                        players -> choices.maxPerTeam = players, "hivecraft.host.teams.perTeam.info"));
        Component listed = choices.whitelistOn
                ? Component.translatable("hivecraft.host.teams.whitelist.count", HostChoices.names(choices.whitelist).size())
                : Component.translatable("hivecraft.host.teams.whitelist.off");
        list.add(choice(HALF, "hivecraft.host.teams.newPlayers", HostChoices.NewPlayers.values(), choices.newPlayers, value -> choices.newPlayers = value),
                Button.builder(Component.translatable("hivecraft.host.teams.whitelist", listed), button -> this.minecraft.setScreen(new WhitelistScreen(this, choices)))
                        .width(HALF).tooltip(tip("hivecraft.host.teams.whitelist.info")).build());

        list.heading(Component.translatable("hivecraft.host.head.spectators"));
        IntSlider watching = this.slider(HALF, 0, HostChoices.MOST_PEOPLE, choices.maxSpectators, people -> Component.translatable("hivecraft.host.teams.maxSpectators", people),
                people -> choices.maxSpectators = people, "hivecraft.host.teams.maxSpectators.info");
        watching.active = choices.spectators;
        list.add(onOff(HALF, "hivecraft.host.teams.spectators", choices.spectators, value -> {
            choices.spectators = value;
            watching.active = value;
        }), watching);
        StringWidget total = list.text(Component.empty());
        this.refresh.add(() -> total.setMessage(Component.translatable("hivecraft.host.teams.total", choices.slots(), choices.maxPlayers, choices.slots() - choices.maxPlayers)));

        list.heading(Component.translatable("hivecraft.host.head.rules"));
        list.add(this.slider(HostChoices.CLAIMED)); // moved from Config: claiming land costs the server nothing
        list.add(choice(HALF, "hivecraft.host.teams.switching", HostChoices.Switching.values(), choices.switching, value -> choices.switching = value),
                onOff(HALF, "hivecraft.host.teams.friendlyFire", choices.friendlyFire, value -> choices.friendlyFire = value));

        // alliances: whether teams may ally, and with that on, the alliances teams start in. Each alliance
        // has a name the host may change, and each team in the game starts in one of them or in none
        list.heading(Component.translatable("hivecraft.host.head.alliances"));
        List<EditBox> allianceNames = new ArrayList<>();
        List<CycleButton<Integer>> starts = new ArrayList<>();
        // what an alliance allows is still to be designed: the button is its place
        list.add(onOff(HALF, "hivecraft.host.teams.alliances", choices.alliances, value -> choices.alliances = value),
                toCome(HALF, "hivecraft.host.teams.allianceRules", "hivecraft.host.teams.allianceRules.info"));
        list.text(Component.translatable("hivecraft.host.teams.alliances.note"));
        for (int alliance = 1; alliance <= HostChoices.MAX_ALLIANCES; alliance++) {
            int number = alliance;
            Component label = Component.translatable("hivecraft.host.teams.alliance", alliance);
            EditBox name = new EditBox(this.font, WIDE - 90 - 2, 20, label);
            name.setMaxLength(32);
            name.setValue(choices.allianceNames.get(alliance - 1));
            name.setHint(Component.literal(HostChoices.allianceDefault(alliance)).withStyle(ChatFormatting.DARK_GRAY));
            name.setResponder(typed -> {
                choices.allianceNames.set(number - 1, typed);
                starts.forEach(button -> button.setValue(button.getValue())); // they name the alliance: worded again
            });
            allianceNames.add(name);
            list.add(new StringWidget(80, 20, label, this.font).alignLeft(), name);
        }
        List<Integer> places = new ArrayList<>();
        for (int alliance = 0; alliance <= HostChoices.MAX_ALLIANCES; alliance++) places.add(alliance);
        for (int index = 0; index < HostChoices.MAX_TEAMS; index++) {
            HostChoices.Team team = choices.teams.get(index);
            Component label = Component.translatable("hivecraft.host.teams.team", index + 1).append(" ")
                    .append(Component.literal("\u25A0 ").withStyle(team.colour)).append(Component.literal(team.name).withStyle(ChatFormatting.WHITE));
            starts.add(list.add(CycleButton.<Integer>builder(alliance -> alliance == 0 ? Component.translatable("hivecraft.host.teams.alliance.none")
                            : Component.literal(choices.allianceName(alliance)))
                    .withValues(places)
                    .withInitialValue(team.alliance)
                    .withTooltip(alliance -> tip("hivecraft.host.teams.alliance.info"))
                    .create(0, 0, WIDE, 20, label, (button, alliance) -> team.alliance = alliance)));
        }
        this.refresh.add(() -> {
            allianceNames.forEach(name -> {
                name.active = choices.alliances;
                name.setEditable(choices.alliances);
            });
            for (int index = 0; index < starts.size(); index++) starts.get(index).active = choices.alliances && choices.playing(index);
        });

        list.heading(Component.translatable("hivecraft.host.head.defeated"));
        CycleButton<HostChoices.DefeatedTo> where = choice(WIDE, "hivecraft.host.teams.defeatedTo", HostChoices.DefeatedTo.values(), choices.defeatedTo,
                value -> choices.defeatedTo = value);
        CycleButton<HostChoices.DefeatedAs> as = choice(WIDE, "hivecraft.host.teams.defeatedAs", HostChoices.DefeatedAs.values(), choices.defeatedAs,
                value -> choices.defeatedAs = value);
        where.active = choices.defeated == HostChoices.Defeated.REASSIGN;
        as.active = choices.defeated == HostChoices.Defeated.DEFEATED_TEAM;
        list.add(choice(WIDE, "hivecraft.host.teams.defeated", HostChoices.Defeated.values(), choices.defeated, value -> {
            choices.defeated = value;
            where.active = value == HostChoices.Defeated.REASSIGN;
            as.active = value == HostChoices.Defeated.DEFEATED_TEAM;
        }));
        list.add(as);
        list.add(where);
        return page;
    }

    /** A filled gold hexagon for a team that may have a hive, an empty grey one for a team that may not. */
    private static Component hiveSymbol(boolean hive) {
        return Component.literal(hive ? "\u2B22" : "\u2B21").withStyle(hive ? ChatFormatting.GOLD : ChatFormatting.GRAY);
    }

    /** The game's port, and where the app answers, its pairing key and a test of both. */
    private SettingsList.Page networkPage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.network"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        list.heading(Component.translatable("hivecraft.host.head.ports"));
        Component portLabel = Component.translatable("hivecraft.network.port");
        EditBox port = new EditBox(this.font, PORT_BOX, 20, portLabel);
        port.setMaxLength(5);
        port.setFilter(typed -> typed.chars().allMatch(Character::isDigit));
        port.setValue(Integer.toString(choices.port));
        port.setTooltip(tip("hivecraft.network.port.info"));
        list.add(new StringWidget(WIDE - PORT_BOX - 10, 20, portLabel, this.font).alignLeft(), port);
        // the line under the box: that the port is free, or in red why a world cannot be created on it
        StringWidget portLine = list.text(Component.empty());
        Runnable look = () -> {
            int number = port.getValue().isEmpty() ? 0 : Integer.parseInt(port.getValue());
            Component problem = HostChoices.portProblem(number);
            port.setTextColor(problem == null ? 0xE0E0E0 : 0xFF5555);
            portLine.setMessage(problem == null ? Component.translatable("hivecraft.network.port.free", number).withStyle(ChatFormatting.GREEN)
                    : problem.copy().withStyle(ChatFormatting.RED));
        };
        port.setResponder(typed -> {
            int number = typed.isEmpty() ? 0 : Integer.parseInt(typed);
            if (HostChoices.portInRange(number)) choices.port = number; // one out of range is not kept: the setup stays on the last good one
            look.run();
        });
        look.run();
        this.refresh.add(() -> {
            if (this.ticks % LOOK_EVERY == 0) look.run(); // something else may have taken it, or let it go
        });

        // the app: where it answers, its pairing key, and a test of both. The game runs only while the
        // app is running and paired with the world
        list.heading(Component.translatable("hivecraft.host.head.app"));
        list.text(Component.translatable("hivecraft.network.app.note"));
        Button test = Button.builder(TEST, this::test).width(HALF).tooltip(tip("hivecraft.network.test.info")).build();
        Runnable changed = () -> { // what the test said was about the address and the key as they were
            test.setMessage(TEST);
            test.setTooltip(tip("hivecraft.network.test.info"));
            if (this.testLine != null) this.testLine.setMessage(choices.appKey.isBlank() ? Component.translatable("hivecraft.network.key.missing").withStyle(ChatFormatting.RED) : Component.empty());
        };
        EditBox app = this.box(list, "hivecraft.network.app", choices.app, typed -> {
            choices.app = typed;
            changed.run();
        });
        app.setMaxLength(200);
        app.setTooltip(tip("hivecraft.network.app.info"));
        EditBox key = this.box(list, "hivecraft.network.key", choices.appKey, typed -> {
            choices.appKey = typed;
            changed.run();
        });
        key.setMaxLength(40);
        key.setHint(Component.translatable("hivecraft.network.key.hint").withStyle(ChatFormatting.DARK_GRAY));
        key.setTooltip(tip("hivecraft.network.key.info"));
        Button load = Button.builder(LOAD, this::load).width(HALF).tooltip(tip("hivecraft.network.load.info")).build();
        list.add(test, load);
        this.testLine = list.text(Component.empty()); // in red while there is no key
        changed.run();
        this.refresh.add(() -> test.active = !choices.app.isBlank() && test.getMessage() != TESTING);
        this.refresh.add(() -> load.active = !choices.app.isBlank() && !choices.appKey.isBlank() && load.getMessage() != TESTING);
        if (this.loadSaid != null) { // what the load just done came to: the page was rebuilt to show what it brought
            load.setMessage(this.loadSaid);
            this.loadSaid = null;
        }
        return page;
    }

    /** Asks the app once whether it is there and takes the key, and has the button say what it answered
     *  (the whole of it under the mouse). Nothing is paired by asking. */
    private void test(Button button) {
        String address = this.choices.app;
        String key = this.choices.appKey;
        button.setMessage(TESTING);
        AppLink.ask(address, key).thenAccept(answer -> this.minecraft.execute(() -> {
            // the address or the key has changed since, or the page was rebuilt
            if (!address.equals(this.choices.app) || !key.equals(this.choices.appKey) || button.getMessage() != TESTING) return;
            String name = "hivecraft.network.test." + answer.name().toLowerCase(Locale.ROOT);
            ChatFormatting colour = answer == AppLink.Answer.READY ? ChatFormatting.GREEN : ChatFormatting.RED;
            button.setMessage(Component.translatable(name).withStyle(colour));
            button.setTooltip(tip(name + ".info"));
        }));
    }

    /** Asks the app for the setup saved on its Set up game page and takes it: every page is filled in from
     *  it, to be looked over and changed before the world is created. The address and the key stay. */
    private void load(Button button) {
        String address = this.choices.app;
        String key = this.choices.appKey;
        button.setMessage(TESTING);
        AppLink.setup(address, key).thenAccept(loaded -> this.minecraft.execute(() -> {
            if (this.minecraft.screen != this || !address.equals(this.choices.app) || !key.equals(this.choices.appKey)) return;
            if (loaded.answer() != AppLink.Answer.READY) {
                String name = "hivecraft.network.test." + loaded.answer().name().toLowerCase(Locale.ROOT);
                button.setMessage(Component.translatable(name).withStyle(ChatFormatting.RED));
                button.setTooltip(tip(name + ".info"));
            } else if (loaded.setup() == null) {
                button.setMessage(Component.translatable("hivecraft.network.load.none").withStyle(ChatFormatting.RED));
                button.setTooltip(tip("hivecraft.network.load.none.info"));
            } else {
                try {
                    this.choices.fromJson(loaded.setup(), this.state);
                    this.loadSaid = Component.translatable("hivecraft.network.load.done").withStyle(ChatFormatting.GREEN);
                } catch (RuntimeException e) { // a setup this game cannot read: what was read before it failed stays
                    this.loadSaid = Component.translatable("hivecraft.network.test.unhealthy").withStyle(ChatFormatting.RED);
                }
                this.rebuildWidgets();
            }
        }));
    }

    private SettingsList.Page worldPage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.world"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        list.heading(Component.translatable("hivecraft.host.head.game"));
        EditBox name = this.box(list, "hivecraft.host.world.name", this.state.getName(), this.state::setName);
        name.setHint(Component.translatable("hivecraft.host.world.name.blank").withStyle(ChatFormatting.RED)); // shown while it is empty
        list.add(CycleButton.builder(Difficulty::getDisplayName)
                .withValues(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD)
                .withInitialValue(this.state.getDifficulty())
                .withTooltip(difficulty -> Tooltip.create(difficulty.getInfo()))
                .create(0, 0, WIDE, 20, Component.translatable("options.difficulty"), (button, difficulty) -> this.state.setDifficulty(difficulty)));
        list.add(onOff(WIDE, "hivecraft.host.starving", choices.starvingKills, value -> choices.starvingKills = value));
        // the example is the vote in a full game: 51% of 8 players is 5
        IntSlider share = this.slider(WIDE, 1, 100, choices.votePercent,
                percent -> Component.translatable("hivecraft.host.commands.share", percent, choices.playersFor(percent), choices.maxPlayers),
                percent -> choices.votePercent = percent, "hivecraft.host.commands.share.info");
        share.active = choices.commands != HostChoices.Commands.OFF;
        list.add(choice(WIDE, "hivecraft.host.commands", HostChoices.Commands.values(), choices.commands, value -> {
            choices.commands = value;
            share.active = value != HostChoices.Commands.OFF;
        }));
        list.add(share);

        list.heading(Component.translatable("hivecraft.host.head.world"));
        this.box(list, "hivecraft.host.world.seed", this.state.getSeed(), this.state::setSeed);
        list.add(toCome(WIDE, "hivecraft.host.world.biases", "hivecraft.host.world.biases.info"));
        list.add(choice(WIDE, "hivecraft.host.resources", StartingResources.values(), choices.resources, value -> choices.resources = value));
        // days 3 (the game's own, and the fewest it allows) to 20, then one more step: never
        int never = LONGEST_INSOMNIA + 1;
        list.add(this.slider(WIDE, HostSettings.VANILLA_INSOMNIA_DAYS, never, choices.insomniaDays == 0 ? never : choices.insomniaDays,
                days -> days == never ? Component.translatable("hivecraft.host.insomnia.never") : Component.translatable("hivecraft.host.insomnia", days),
                days -> choices.insomniaDays = days == never ? 0 : days, "hivecraft.host.insomnia.info"));
        list.add(this.slider(WIDE, 1, 100, choices.sleepingPercent,
                percent -> Component.translatable("hivecraft.host.sleeping", percent, choices.playersFor(percent), choices.maxPlayers),
                percent -> choices.sleepingPercent = percent, "hivecraft.host.sleeping.info"));

        list.heading(Component.translatable("hivecraft.host.head.lives"));
        list.add(this.slider(HostChoices.PLAYER_LIVES));
        list.add(this.slider(HostChoices.TEAM_LIVES));
        list.add(choice(HALF, "hivecraft.host.world.drain", HostChoices.LivesDrain.values(), choices.livesDrain, value -> choices.livesDrain = value),
                onOff(HALF, "hivecraft.host.world.buyLives", choices.buyLives, value -> choices.buyLives = value));

        list.heading(Component.translatable("hivecraft.host.head.spawning"));
        IntSlider apart = this.slider(HostChoices.SPAWN_DISTANCE);
        apart.active = choices.spawning == HostChoices.Spawning.TEAMS;
        list.add(choice(WIDE, "hivecraft.host.world.spawning", HostChoices.Spawning.values(), choices.spawning, value -> {
            choices.spawning = value;
            apart.active = value == HostChoices.Spawning.TEAMS;
        }));
        list.add(apart);

        list.heading(Component.translatable("hivecraft.host.head.start"));
        list.add(this.slider(HostChoices.FORFEIT_DAYS));
        return page;
    }

    /** The ways to win and the time limit, all greyed out until they are built; then whether allied teams
     *  may win together and how it is settled if not, and what happens after a win. */
    private SettingsList.Page winPage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.win"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        list.heading(Component.translatable("hivecraft.host.head.conditions"));
        list.text(Component.translatable("hivecraft.host.win.note"));
        for (HostChoices.Win way : new HostChoices.Win[] {HostChoices.Win.REGICIDE, HostChoices.Win.DEATHMATCH, HostChoices.Win.EXODUS, HostChoices.Win.SCORE, HostChoices.Win.WONDER, HostChoices.Win.CAPTURE_THE_FLAG}) {
            // greyed out until the way is built: none can be turned on yet
            CycleButton<Boolean> on = onOff(HALF, "hivecraft.host.win." + way.name().toLowerCase(Locale.ROOT), choices.wins(way), value -> choices.wins.put(way, value));
            on.active = false;
            list.add(on, toCome(HALF, "hivecraft.host.win.settings", "hivecraft.host.win.settings.info"));
        }

        list.heading(Component.translatable("hivecraft.host.head.time"));
        // 5 to 200 days in steps of 5
        IntSlider length = this.slider(WIDE, 1, LONGEST_GAME / 5, choices.lengthDays / 5,
                step -> Component.translatable("hivecraft.host.win.length", step * 5), step -> choices.lengthDays = step * 5, "hivecraft.host.win.length.info");
        CycleButton<HostChoices.Tiebreak> tiebreak = choice(WIDE, "hivecraft.host.win.tiebreak", HostChoices.Tiebreak.values(), choices.tiebreak, value -> choices.tiebreak = value);
        CycleButton<HostChoices.Stalemate> stalemate = choice(HALF, "hivecraft.host.win.stalemate", HostChoices.Stalemate.values(), choices.stalemate, value -> choices.stalemate = value);
        Runnable timed = () -> {
            boolean on = choices.wins(HostChoices.Win.TIME);
            length.active = on;
            tiebreak.active = on;
            stalemate.active = on;
        };
        CycleButton<Boolean> time = onOff(WIDE, "hivecraft.host.win.time", choices.wins(HostChoices.Win.TIME), value -> {
            choices.wins.put(HostChoices.Win.TIME, value);
            timed.run();
        });
        time.active = false; // greyed out with the ways to win: not built yet
        list.add(time);
        list.add(length);
        list.add(tiebreak);
        list.add(stalemate, toCome(HALF, "hivecraft.host.win.suddenDeath", "hivecraft.host.win.settings.info"));
        timed.run();

        // allied teams that win together: both winners, or settled between them, by score or by a sudden
        // death that starts after a grace period
        list.heading(Component.translatable("hivecraft.host.head.after"));
        IntSlider grace = this.slider(HostChoices.SUDDEN_DEATH_GRACE);
        List<CycleButton<HostChoices.JointWinners>> settle = new ArrayList<>();
        Runnable allied = () -> {
            settle.forEach(button -> button.active = !choices.alliedVictory);
            grace.active = !choices.alliedVictory && choices.jointWinners == HostChoices.JointWinners.SUDDEN_DEATH;
        };
        list.add(onOff(WIDE, "hivecraft.host.win.alliedVictory", choices.alliedVictory, value -> {
            choices.alliedVictory = value;
            allied.run();
        }));
        settle.add(list.add(choice(WIDE, "hivecraft.host.win.joint", HostChoices.JointWinners.values(), choices.jointWinners, value -> {
            choices.jointWinners = value;
            allied.run();
        })));
        list.add(grace);
        allied.run();
        list.add(choice(WIDE, "hivecraft.host.win.after", HostChoices.AfterWin.values(), choices.afterWin, value -> choices.afterWin = value));
        return page;
    }

    /** The hive's fuel and disk limits, its turtles, and how fast the threat to it grows (the starting values
     *  that v1 had are v1's); then the colony's settings, suggestions only. */
    private SettingsList.Page hivePage() {
        SettingsList.Page page = new SettingsList.Page(Component.translatable("hivecraft.host.tab.hivecraft"), this.minecraft);
        SettingsList list = page.list;
        HostChoices choices = this.choices;

        list.heading(Component.translatable("hivecraft.host.head.hive"));
        HostChoices.HIVE.forEach(setting -> list.add(this.slider(setting)));

        // chunk-loading turtles are a cost to the server, and so on Config, under Team limits
        list.heading(Component.translatable("hivecraft.host.head.turtles"));
        list.add(onOff(WIDE, "hivecraft.host.hive.capturable", choices.capturableTurtles, value -> choices.capturableTurtles = value));

        list.heading(Component.translatable("hivecraft.host.head.threat"));
        HostChoices.THREAT.forEach(setting -> list.add(this.slider(setting)));

        // the colony's own settings: MineColonies' as the pack runs it. Suggestions only so far: each is a
        // button greyed out, showing the value the pack has now, and none is recorded in the setup
        list.heading(Component.translatable("hivecraft.host.head.colony"));
        list.text(Component.translatable("hivecraft.host.colony.note"));
        this.suggested(list, "hivecraft.host.head.citizens", "startingCitizens", "disease");
        this.suggested(list, "hivecraft.host.head.land", "startingSize", "maxSize", "apart", "otherDimensions", "keptLoaded");
        this.suggested(list, "hivecraft.host.head.raids", "raids", "raidNights", "maxRaiders", "raidersBreakBlocks", "raidersBreakDoors");
        this.suggested(list, "hivecraft.host.head.defence", "guardDamage", "guardHealth", "mobsAttackCitizens", "pvp", "explosions");
        return page;
    }

    /** A heading and, under it, a greyed-out button for each setting suggested: hivecraft.host.colony.<id>. */
    private void suggested(SettingsList list, String headingKey, String... ids) {
        list.heading(Component.translatable(headingKey));
        for (String id : ids) list.add(toCome(WIDE, "hivecraft.host.colony." + id, "hivecraft.host.colony." + id + ".info"));
    }

    /** A slider over whole numbers, lowest to highest, that words itself. */
    static class IntSlider extends AbstractSliderButton {
        private final int lowest;
        private final int highest;
        private final IntFunction<Component> words;
        private final IntConsumer changed;

        IntSlider(int width, int lowest, int highest, int start, IntFunction<Component> words, IntConsumer changed, Component tooltip) {
            super(0, 0, width, 20, CommonComponents.EMPTY, (Mth.clamp(start, lowest, highest) - lowest) / (double) (highest - lowest));
            this.lowest = lowest;
            this.highest = highest;
            this.words = words;
            this.changed = changed;
            this.setTooltip(Tooltip.create(tooltip));
            this.updateMessage();
        }

        private int number() {
            return Mth.clamp((int) Math.round(this.lowest + this.value * (this.highest - this.lowest)), this.lowest, this.highest);
        }

        /** Words the slider again, where they follow something set elsewhere. */
        void reword() {
            this.updateMessage();
        }

        /** Moves the slider to a number without telling anyone: for a slider another setting has pushed. */
        void set(int number) {
            this.value = (Mth.clamp(number, this.lowest, this.highest) - this.lowest) / (double) (this.highest - this.lowest);
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(this.words.apply(this.number()));
        }

        @Override
        protected void applyValue() {
            this.changed.accept(this.number());
        }
    }
}

package com.whileytrue.hivecraft.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * System, Determine Recommended Settings: asks how many teams, how many players and how many spectators the
 * host wants (each slider on its own, with the two counted together under them), and the performance rating
 * they want the game to come to on this computer. The answer (HostChoices.recommend) is kept, and shown in a
 * gold box on the System page, where a button sets the game up that way; nothing is changed from here.
 *
 * Only four of the settings recommended have a sum behind them. The rest are first guesses by the rating,
 * until they come from measuring: a session of stress tests, simulated games run under load, is planned
 * (docs/v2.md).
 */
class RecommendScreen extends Screen {
    private final HostGameScreen setup;
    private final HostChoices choices;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private int teams;
    private int players;
    private int spectators;
    private int rating = 1; // the performance rating wanted: 0 Low, 1 Moderate, 2 High, 3 Ultra-High

    RecommendScreen(HostGameScreen setup, HostChoices choices) {
        super(Component.translatable("hivecraft.recommend.title"));
        this.setup = setup;
        this.choices = choices;
        HostChoices.Recommended last = choices.recommended; // asked before: begin from the same answers
        this.teams = last != null ? last.teams() : choices.teamCount;
        this.players = last != null ? last.players() : choices.maxPlayers;
        this.spectators = last != null ? last.spectators() : choices.spectators ? choices.maxSpectators : 0;
        if (last != null) this.rating = last.rating();
    }

    @Override
    protected void init() {
        int mostTeams = HostChoices.MAX_TEAMS;
        this.layout.addTitleHeader(this.title, this.font);
        LinearLayout rows = this.layout.addToContents(LinearLayout.vertical().spacing(8));
        if (mostTeams > 1) {
            rows.addChild(new HostGameScreen.IntSlider(310, 1, mostTeams, this.teams, teams -> Component.translatable("hivecraft.recommend.teams", teams),
                    teams -> this.teams = teams, Component.translatable("hivecraft.recommend.teams.info")));
        } else {
            rows.addChild(new StringWidget(310, 20, Component.translatable("hivecraft.recommend.teams", 1), this.font));
        }
        // players and spectators are asked apart from each other; the line under them counts both
        int most = HostChoices.MOST_PEOPLE;
        StringWidget total = new StringWidget(310, 20, this.total(), this.font);
        rows.addChild(new HostGameScreen.IntSlider(310, 1, most, this.players, players -> Component.translatable("hivecraft.recommend.players", players),
                players -> {
                    this.players = players;
                    total.setMessage(this.total());
                }, Component.translatable("hivecraft.recommend.players.info")));
        rows.addChild(new HostGameScreen.IntSlider(310, 0, most, this.spectators, spectators -> Component.translatable("hivecraft.recommend.spectators", spectators),
                spectators -> {
                    this.spectators = spectators;
                    total.setMessage(this.total());
                }, Component.translatable("hivecraft.recommend.spectators.info")));
        rows.addChild(total);
        rows.addChild(CycleButton.<Integer>builder(level -> Component.translatable("hivecraft.host.impact." + level).withStyle(style -> style.withColor(HostGameScreen.IMPACT_COLOURS[level])))
                .withValues(0, 1, 2, 3)
                .withInitialValue(this.rating)
                .withTooltip(level -> HostGameScreen.tip("hivecraft.recommend.impact.info"))
                .create(0, 0, 310, 20, Component.translatable("hivecraft.recommend.impact"), (button, level) -> this.rating = level));
        rows.addChild(new StringWidget(310, 20, Component.translatable("hivecraft.recommend.note"), this.font));

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(Component.translatable("hivecraft.recommend.determine"), button -> {
            this.choices.recommended = this.choices.recommend(this.teams, this.players, this.spectators, this.rating);
            this.onClose();
        }).build());
        footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose()).build());
        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    private Component total() {
        return Component.translatable("hivecraft.host.teams.total", this.players + this.spectators, this.players, this.spectators);
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
    }

    @Override
    public void onClose() {
        this.setup.reopen();
    }
}

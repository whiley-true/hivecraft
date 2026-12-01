package com.whileytrue.hivecraft.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.CommonLayouts;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Who may join a game being set up: anyone the host lets on to the server, or only the players named. */
class WhitelistScreen extends Screen {
    private final HostGameScreen setup;
    private final HostChoices choices;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);

    WhitelistScreen(HostGameScreen setup, HostChoices choices) {
        super(Component.translatable("hivecraft.whitelist.title"));
        this.setup = setup;
        this.choices = choices;
    }

    @Override
    protected void init() {
        this.layout.addTitleHeader(this.title, this.font);
        LinearLayout rows = this.layout.addToContents(LinearLayout.vertical().spacing(8));

        Component namesLabel = Component.translatable("hivecraft.whitelist.names");
        EditBox names = new EditBox(this.font, 308, 20, namesLabel);
        names.setMaxLength(2000);
        names.setValue(this.choices.whitelist);
        names.setResponder(value -> this.choices.whitelist = value);
        names.setEditable(this.choices.whitelistOn);

        rows.addChild(CycleButton.onOffBuilder(this.choices.whitelistOn)
                .withTooltip(on -> Tooltip.create(Component.translatable("hivecraft.host.teams.whitelist.info")))
                .create(0, 0, 310, 20, Component.translatable("hivecraft.whitelist.on"), (button, on) -> {
                    this.choices.whitelistOn = on;
                    names.setEditable(on);
                }));
        rows.addChild(CommonLayouts.labeledElement(this.font, names, namesLabel));

        this.layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(200).build());
        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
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

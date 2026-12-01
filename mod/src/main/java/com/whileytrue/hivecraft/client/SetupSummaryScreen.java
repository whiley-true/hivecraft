package com.whileytrue.hivecraft.client;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.FittingMultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The whole setup of a world about to be created, to read or copy. Always shown when the host chooses
 * Create World; the world is created from here. Escape goes back to the setup instead.
 *
 * Above the setup, the players on the whitelist are listed by name (or that there is none): they are in
 * the setup too, but the host should see who can join without reading for it. Copy to Clipboard copies
 * the setup alone.
 *
 * The last choice of the setup is made here, under the text: the player start type, which says when the
 * players who join may move (WorldStart acts on it). The text is written again whenever it changes.
 *
 * The port the game is open to other players on (every game is a multiplayer game: HiveCraftClient opens it)
 * is set on the Network page and named here. A world cannot be created while something else on this computer
 * is using it: Create World is greyed out and the line above it says why. The port is looked at again every
 * second, so freeing it is enough, and once more as Create World is pressed.
 */
public class SetupSummaryScreen extends Screen {
    private static final int TEXT_WIDTH = 300;
    private static final String START = "hivecraft.summary.start";
    private static final String PORT = "hivecraft.summary.port";
    private static final int LOOK_EVERY = 20; // ticks between looking whether the port is still free

    private final Screen setup;
    private final HostChoices choices;
    private final Supplier<String> config;
    private final Runnable create;
    private Button createButton;
    private Component portProblem; // why the world cannot be created on the setup's port; null = it can
    private int ticks;

    /** @param config the setup as JSON, as the choices stand when it is asked for */
    public SetupSummaryScreen(Screen setup, HostChoices choices, Supplier<String> config, Runnable create) {
        super(Component.translatable("hivecraft.summary.title"));
        this.setup = setup;
        this.choices = choices;
        this.config = config;
        this.create = create;
    }

    @Override
    protected void init() {
        String text = this.config.get();
        int left = this.width / 2 - TEXT_WIDTH / 2;
        this.addRenderableWidget(new FittingMultiLineTextWidget(left, 26, TEXT_WIDTH, this.height - 26 - 86, this.whitelisted().append(Component.literal(text)), this.font));

        this.addRenderableWidget(CycleButton.<HostChoices.StartType>builder(type -> Component.translatable(START + "." + type.name().toLowerCase(Locale.ROOT)))
                .withValues(HostChoices.StartType.values())
                .withInitialValue(this.choices.startType)
                .withTooltip(type -> HostGameScreen.tip(START + ".info"))
                .create(this.width / 2 - 154, this.height - 78, 308, 20, Component.translatable(START), (button, type) -> {
                    this.choices.startType = type;
                    this.rebuildWidgets(); // the text names the start type
                }));

        this.createButton = Button.builder(Component.translatable("hivecraft.host.create"), button -> {
            this.lookAtPort(); // it may have been taken since it was last looked at
            if (this.portProblem == null) this.create.run();
        }).bounds(this.width / 2 + 4, this.height - 28, 150, 20).build();

        this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.summary.copy"), button -> {
            this.minecraft.keyboardHandler.setClipboard(text);
            button.setMessage(Component.translatable("hivecraft.summary.copied"));
        }).bounds(this.width / 2 - 154, this.height - 28, 150, 20).build());
        this.addRenderableWidget(this.createButton);
        this.lookAtPort();
    }

    /** Above the setup: every player on the whitelist by name, one to a line, or that there is no whitelist. */
    private MutableComponent whitelisted() {
        if (!this.choices.whitelistOn) return Component.translatable("hivecraft.summary.whitelist.off").withStyle(ChatFormatting.YELLOW).append("\n\n");
        List<String> names = HostChoices.names(this.choices.whitelist);
        MutableComponent words = Component.translatable("hivecraft.summary.whitelist", names.size()).withStyle(ChatFormatting.YELLOW);
        if (names.isEmpty()) words.append(Component.literal("\n").append(Component.translatable("hivecraft.summary.whitelist.none")).withStyle(ChatFormatting.RED));
        for (String name : names) words.append(Component.literal("\n" + name).withStyle(ChatFormatting.WHITE));
        return words.append("\n\n");
    }

    /** Decides whether the world can be created on the setup's port: it must be free on this computer
     *  right now. */
    private void lookAtPort() {
        Component problem = HostChoices.portProblem(this.choices.port);
        this.portProblem = problem == null ? null : Component.translatable(PORT + ".problem", problem);
        this.createButton.active = this.portProblem == null;
        this.createButton.setTooltip(this.portProblem == null ? null : Tooltip.create(this.portProblem));
    }

    @Override
    public void tick() {
        super.tick();
        if (++this.ticks % LOOK_EVERY == 0) this.lookAtPort();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFF);
        // the port other players join on, or in red why the world cannot be created on it
        graphics.drawCenteredString(this.font, this.portProblem == null ? Component.translatable(PORT, this.choices.port) : this.portProblem,
                this.width / 2, this.height - 48, this.portProblem == null ? 0xFFFFFF : 0xFF5555);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.setup);
    }
}

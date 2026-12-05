package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.world.HostSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.FittingMultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.HttpUtil;

/**
 * The setup of a world about to be created, as it was fetched from the HiveCraft app: what the world is
 * called and the few things the game itself is told as the world is made (difficulty, seed, distances),
 * in words. Always shown before a world is created; the world is created from here. Nothing can be changed
 * here: the setup is changed in the app and fetched again. Escape goes back to the Host Game screen.
 *
 * The rest of the setup is the app's to show, on its Set up game page: the setup's own text (JSON) was
 * shown here until 2.48.0, names and all, and is not any more.
 *
 * The port the game is open to other players on (every game is a multiplayer game: HiveCraftClient opens
 * it) is the setup's, and named here. A world cannot be created while something else on this computer is
 * using it: Create World is greyed out and the line above it says why. The port is looked at again every
 * second, so freeing it is enough, and once more as Create World is pressed.
 */
public class SetupSummaryScreen extends Screen {
    private static final int TEXT_WIDTH = 300;
    private static final int TEXT_TOP = 36;
    private static final String PORT = "hivecraft.summary.port";
    private static final int LOOK_EVERY = 20; // ticks between looking whether the port is still free

    private final Screen back;
    private final AppSetup setup;
    private final Runnable create;
    private Button createButton;
    private Component portProblem; // why the world cannot be created on the setup's port; null = it can
    private int ticks;

    public SetupSummaryScreen(Screen back, AppSetup setup, Runnable create) {
        super(Component.translatable("hivecraft.summary.title"));
        this.back = back;
        this.setup = setup;
        this.create = create;
    }

    @Override
    protected void init() {
        int left = this.width / 2 - TEXT_WIDTH / 2;
        this.addRenderableWidget(new FittingMultiLineTextWidget(left, TEXT_TOP, TEXT_WIDTH, this.height - TEXT_TOP - 58, this.summary(), this.font));

        this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> this.onClose())
                .bounds(this.width / 2 - 104, this.height - 28, 100, 20).build());
        this.createButton = this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.host.create"), button -> {
            this.lookAtPort(); // it may have been taken since it was last looked at
            if (this.portProblem == null) this.create.run();
        }).bounds(this.width / 2 + 4, this.height - 28, 100, 20).build());
        this.lookAtPort();
    }

    /** What the game is told of the setup as the world is made, a line each; the rest is the app's to show. */
    private MutableComponent summary() {
        MutableComponent words = Component.empty();
        words.append(line("hivecraft.summary.world", Component.literal(this.setup.name().isBlank() ? "?" : this.setup.name())));
        words.append(line("hivecraft.summary.difficulty", this.setup.difficulty().getDisplayName()));
        words.append(line("hivecraft.summary.seed", this.setup.seed().isBlank() ? Component.translatable("hivecraft.summary.seed.random") : Component.literal(this.setup.seed())));
        words.append(line("hivecraft.summary.view", Component.literal(String.valueOf(this.setup.viewDistance()))));
        words.append(line("hivecraft.summary.simulation", Component.literal(String.valueOf(this.setup.simulationDistance()))));
        return words.append("\n").append(Component.translatable("hivecraft.summary.rest").withStyle(ChatFormatting.GRAY));
    }

    private static MutableComponent line(String key, Component value) {
        return Component.translatable(key).withStyle(ChatFormatting.YELLOW).append(Component.literal(" ").append(value).withStyle(ChatFormatting.WHITE)).append("\n");
    }

    /** Decides whether the world can be created on the setup's port: it must be free on this computer
     *  right now. */
    private void lookAtPort() {
        int port = this.setup.port();
        boolean free = port >= HostSettings.LOWEST_PORT && port <= HostSettings.HIGHEST_PORT && HttpUtil.isPortAvailable(port);
        this.portProblem = free ? null : Component.translatable(PORT + ".problem", port);
        this.createButton.active = free;
        this.createButton.setTooltip(free ? null : Tooltip.create(this.portProblem));
    }

    @Override
    public void tick() {
        super.tick();
        if (++this.ticks % LOOK_EVERY == 0) this.lookAtPort();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 8, 0xFFFFFF);
        graphics.drawCenteredString(this.font, Component.translatable("hivecraft.summary.from"), this.width / 2, 21, 0xA0A0A0);
        // the port other players join on, or in red why the world cannot be created on it
        graphics.drawCenteredString(this.font, this.portProblem == null ? Component.translatable(PORT, this.setup.port()) : this.portProblem,
                this.width / 2, this.height - 46, this.portProblem == null ? 0xFFFFFF : 0xFF5555);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.back);
    }
}

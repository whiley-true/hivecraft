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
 * The whole setup of a world about to be created, as it was fetched from the HiveCraft app, to read or
 * copy. Always shown before a world is created; the world is created from here. Nothing can be changed
 * here: the setup is changed in the app and fetched again. Escape goes back to the Host Game screen.
 *
 * Above the setup, the players on the whitelist are listed by name (or that there is none): they are in
 * the setup too, but the host should see who can join without reading for it. Copy to Clipboard copies
 * the setup alone.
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
        this.addRenderableWidget(new FittingMultiLineTextWidget(left, TEXT_TOP, TEXT_WIDTH, this.height - TEXT_TOP - 58,
                this.whitelisted().append(Component.literal(this.setup.json())), this.font));

        this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.summary.copy"), button -> {
            this.minecraft.keyboardHandler.setClipboard(this.setup.json());
            button.setMessage(Component.translatable("hivecraft.summary.copied"));
        }).bounds(this.width / 2 - 154, this.height - 28, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> this.onClose())
                .bounds(this.width / 2 - 50, this.height - 28, 100, 20).build());
        this.createButton = this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.host.create"), button -> {
            this.lookAtPort(); // it may have been taken since it was last looked at
            if (this.portProblem == null) this.create.run();
        }).bounds(this.width / 2 + 54, this.height - 28, 100, 20).build());
        this.lookAtPort();
    }

    /** Above the setup: every player on the whitelist by name, one to a line, or that there is no whitelist. */
    private MutableComponent whitelisted() {
        if (!this.setup.whitelistOn()) return Component.translatable("hivecraft.summary.whitelist.off").withStyle(ChatFormatting.YELLOW).append("\n\n");
        MutableComponent words = Component.translatable("hivecraft.summary.whitelist", this.setup.whitelist().size()).withStyle(ChatFormatting.YELLOW);
        if (this.setup.whitelist().isEmpty()) words.append(Component.literal("\n").append(Component.translatable("hivecraft.summary.whitelist.none")).withStyle(ChatFormatting.RED));
        for (String name : this.setup.whitelist()) words.append(Component.literal("\n" + name).withStyle(ChatFormatting.WHITE));
        return words.append("\n\n");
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

package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.whileytrue.hivecraft.HiveCraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * HiveCraft's title screen: Join Game, Host Game, Options, Quit Game, and nothing else. It is a screen of
 * our own rather than the game's with buttons taken off, so nothing another mod adds to the game's title
 * screen (NeoForge's Mods button, Realms, the update marker) shows up here.
 *
 * The logo reads HIVECRAFT: the game's own logo, drawn from the player's game as it is, with a picture of
 * ours on top: a sprayed line through MINE and HIVE sprayed above it. We ship only that picture
 * (tools/logo_spray.py draws it), never a copy of Mojang's logo.
 *
 * Join Game is the game's server list. Host Game is for a host playing on their own computer: it carries
 * on with a world, or creates one from the setup saved in the HiveCraft app (HostGameScreen, which takes
 * the place of the game's create-world screen wherever that is opened). No game is set up in the game.
 *
 * Laid out as the game's own title screen is: the two ways into a game full width, then Options and Quit
 * Game side by side under a wider gap.
 */
public class HiveTitleScreen extends Screen {
    private static final Component COPYRIGHT = Component.translatable("title.credits");
    private static final ResourceLocation SPRAY = ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "textures/gui/logo_spray.png");
    // the spray's size on screen, and where its corner sits against the logo's (256 wide, 30 down, centred)
    private static final int SPRAY_WIDTH = 136;
    private static final int SPRAY_HEIGHT = 56;
    private static final int SPRAY_X = -6;
    private static final int SPRAY_Y = 6;
    private static final int LOGO_WIDTH = 256;

    private static final int BUTTON_WIDTH = 200;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_STEP = 24;
    private static final int HALF_WIDTH = 98;
    private static final int LOWER_GAP = 12; // more room above Options and Quit Game, as the game has

    private final LogoRenderer logo = new LogoRenderer(false);

    public HiveTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - BUTTON_WIDTH / 2;
        int top = this.height / 4 + 48;

        addButton("hivecraft.menu.join", left, top, BUTTON_WIDTH, () -> this.minecraft.setScreen(new JoinMultiplayerScreen(this)))
                .setTooltip(Tooltip.create(Component.translatable("hivecraft.menu.join.info")));
        addButton("hivecraft.menu.host", left, top + BUTTON_STEP, BUTTON_WIDTH, () -> CreateWorldScreen.openFresh(this.minecraft, this))
                .setTooltip(Tooltip.create(Component.translatable("hivecraft.menu.host.info")));
        int lower = top + BUTTON_STEP * 2 + LOWER_GAP;
        addButton("hivecraft.menu.options", left, lower, HALF_WIDTH, () -> this.minecraft.setScreen(new OptionsScreen(this, this.minecraft.options)));
        addButton("hivecraft.menu.quit", left + BUTTON_WIDTH - HALF_WIDTH, lower, HALF_WIDTH, this.minecraft::stop);

        // Mojang's copyright line stays, where the game has it, and still opens the credits
        int copyrightWidth = this.font.width(COPYRIGHT);
        this.addRenderableWidget(new PlainTextButton(this.width - copyrightWidth - 2, this.height - 10, copyrightWidth, 10,
                COPYRIGHT, button -> this.minecraft.setScreen(new CreditsAndAttributionScreen(this)), this.font));
    }

    private Button addButton(String key, int x, int y, int width, Runnable action) {
        return this.addRenderableWidget(Button.builder(Component.translatable(key), button -> action.run())
                .bounds(x, y, width, BUTTON_HEIGHT)
                .build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        this.logo.renderLogo(graphics, this.width, 1.0F);
        RenderSystem.enableBlend();
        graphics.blit(SPRAY, this.width / 2 - LOGO_WIDTH / 2 + SPRAY_X, SPRAY_Y, SPRAY_WIDTH, SPRAY_HEIGHT,
                0.0F, 0.0F, SPRAY_WIDTH * 2, SPRAY_HEIGHT * 2, SPRAY_WIDTH * 2, SPRAY_HEIGHT * 2);
    }

    /** The turning panorama alone: no blur and no darkening over it, as on the game's title screen. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderPanorama(graphics, partialTick);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

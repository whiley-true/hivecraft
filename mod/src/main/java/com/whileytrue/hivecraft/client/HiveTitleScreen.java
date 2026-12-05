package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.world.AppLink;
import net.minecraft.client.gui.GuiGraphics;
import java.net.URI;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.StringWidget;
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
 * Host Game is greyed out until the HiveCraft app answers: no world is made without the app, and a world
 * carried on with is frozen without it. While this screen is up the app is asked every two seconds whether
 * it is well (AppLink.ask, at HiveConfig.appAddress), so the button comes on by itself once the app is
 * started. The last answer is kept between visits, so the button does not flicker on the way back here.
 *
 * Between Join Game and Host Game is a line of words and a small box with the port the app is looked for on. It is the port of the address in
 * the mod's settings file, and typing another saves it there and asks the app again at once. The HiveCraft
 * menu (cli.py) writes the same line when it starts the app, so the box is for a game the menu cannot
 * reach. An address on another computer cannot be said with a port alone: the box is then locked, and the
 * line under the mouse gives the address.
 *
 * Laid out as the game's own title screen is: three full-width rows (Join Game, the port, Host Game), then
 * Options and Quit Game side by side under a wider gap.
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
    private static final int PORT_WIDTH = 44; // five digits

    private static final int ASK_EVERY = 40; // ticks: two seconds
    private static final Tooltip HOST_ON = Tooltip.create(Component.translatable("hivecraft.menu.host.info"));
    private static final Tooltip HOST_OFF = Tooltip.create(Component.translatable("hivecraft.menu.host.off"));
    private static boolean appWell; // what the app last answered
    private static boolean asking;

    private final LogoRenderer logo = new LogoRenderer(false);
    private Button host;
    private int untilAsk;

    public HiveTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - BUTTON_WIDTH / 2;
        int top = this.height / 4 + 48;

        addButton("hivecraft.menu.join", left, top, BUTTON_WIDTH, () -> this.minecraft.setScreen(new JoinMultiplayerScreen(this)))
                .setTooltip(Tooltip.create(Component.translatable("hivecraft.menu.join.info")));
        this.addRenderableWidget(new StringWidget(left, top + BUTTON_STEP, BUTTON_WIDTH - PORT_WIDTH - 4, BUTTON_HEIGHT,
                Component.translatable("hivecraft.menu.port.label"), this.font).alignLeft());
        this.addPortBox(left + BUTTON_WIDTH - PORT_WIDTH, top + BUTTON_STEP);
        this.host = addButton("hivecraft.menu.host", left, top + BUTTON_STEP * 2, BUTTON_WIDTH, () -> CreateWorldScreen.openFresh(this.minecraft, this));
        this.showApp();
        int lower = top + BUTTON_STEP * 3 + LOWER_GAP;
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

    /** The port the app is looked for on. Locked when the settings file has an address on another computer. */
    private void addPortBox(int x, int y) {
        String address = HiveConfig.appAddress();
        URI at = AppLink.page(address, "");
        boolean here = at != null && ("127.0.0.1".equals(at.getHost()) || "localhost".equals(at.getHost()));
        int port = at == null ? -1 : at.getPort() != -1 ? at.getPort() : "https".equals(at.getScheme()) ? 443 : 80;
        // one pixel in on every side: a box draws its border outside the size it is given
        EditBox box = new EditBox(this.font, x + 1, y + 1, PORT_WIDTH - 2, BUTTON_HEIGHT - 2, Component.translatable("hivecraft.menu.port"));
        box.setMaxLength(5);
        box.setFilter(typed -> typed.chars().allMatch(Character::isDigit));
        box.setValue(port > 0 ? Integer.toString(port) : "");
        box.setEditable(here);
        box.setTooltip(Tooltip.create(here ? Component.translatable("hivecraft.menu.port.info")
                : Component.translatable("hivecraft.menu.port.elsewhere", address)));
        box.setResponder(typed -> {
            int wanted = typed.isEmpty() ? 0 : Integer.parseInt(typed);
            if (wanted < 1 || wanted > 65535) return;
            String next = "http://127.0.0.1:" + wanted;
            if (next.equals(HiveConfig.appAddress())) return;
            HiveConfig.APP_ADDRESS.set(next);
            HiveConfig.APP_ADDRESS.save();
            appWell = false; // nothing is known about the new port yet
            this.showApp();
            this.untilAsk = 0;
        });
        this.addRenderableWidget(box);
    }

    @Override
    protected void setInitialFocus() { // or the box takes the keyboard as the screen opens
    }

    private void showApp() {
        this.host.active = appWell;
        this.host.setTooltip(appWell ? HOST_ON : HOST_OFF);
    }

    @Override
    public void tick() {
        super.tick();
        if (--this.untilAsk > 0 || asking) return;
        this.untilAsk = ASK_EVERY;
        asking = true;
        String address = HiveConfig.appAddress();
        AppLink.ask(address, "").thenAccept(answer -> this.minecraft.execute(() -> {
            asking = false;
            if (!address.equals(HiveConfig.appAddress())) { // the port was changed while this was out: ask again
                this.untilAsk = 0;
                return;
            }
            appWell = answer == AppLink.Answer.NO_KEY; // well, and no key was sent to try
            if (this.host != null) this.showApp();
        }));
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

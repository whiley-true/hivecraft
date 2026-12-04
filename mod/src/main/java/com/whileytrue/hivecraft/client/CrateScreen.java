package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.crate.CrateMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * A crate's screen. It has no picture of its own: it draws the dispenser's, paints over the nine
 * slots and puts the crate's own square of the same slot frames in the middle, so a resource pack
 * restyles it too.
 */
public final class CrateScreen extends AbstractContainerScreen<CrateMenu> {
    private static final ResourceLocation DISPENSER = ResourceLocation.withDefaultNamespace("textures/gui/container/dispenser.png");
    /** The dispenser's nine slots on its picture, and the colour of the panel around them. */
    private static final int GRID_LEFT = 61, GRID_TOP = 16, GRID_SIZE = 54, FRAME = 18;
    private static final int PANEL = 0xFFC6C6C6;

    public CrateScreen(CrateMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    /** Client only: called from the mod's constructor when there is a client to draw on. */
    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterMenuScreensEvent event) -> {
            event.register(HiveKit.SMALL_CRATE_MENU.get(), CrateScreen::new);
            event.register(HiveKit.CRATE_MENU.get(), CrateScreen::new);
        });
    }

    @Override
    protected void init() {
        super.init();
        titleLabelX = (imageWidth - font.width(title)) / 2;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = (width - imageWidth) / 2;
        int y = (height - imageHeight) / 2;
        graphics.blit(DISPENSER, x, y, 0, 0, imageWidth, imageHeight);
        graphics.fill(x + GRID_LEFT, y + GRID_TOP, x + GRID_LEFT + GRID_SIZE, y + GRID_TOP + GRID_SIZE, PANEL);
        int side = menu.side();
        for (int row = 0; row < side; row++) {
            for (int col = 0; col < side; col++) {
                graphics.blit(DISPENSER, x + CrateMenu.left(side) - 1 + col * FRAME, y + CrateMenu.top(side) - 1 + row * FRAME, GRID_LEFT, GRID_TOP, FRAME, FRAME);
            }
        }
    }
}

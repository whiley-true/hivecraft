package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.net.HudPayload;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Draws the counters the server sends (Countdowns) in the top left corner: the time left to found a hive,
 *  and under it the mobs' difficulty. Each is drawn only while there is something to count: the difficulty
 *  not until it would read more than 0.0. The two are drawn alike, white words and a coloured number.
 *  Nothing is drawn with the HUD hidden (F1) or under the debug screen (F3), which uses the same corner.
 *
 *  Improved Mobs draws a difficulty of its own in this corner unless its "Show Difficulty" is off, as the
 *  pack's config/improvedmobs/client.toml has it: with it on, the two lie on top of each other. */
final class HudCounters {
    private static final int LEFT = 5;
    private static final int TOP = 5;
    private static final int LINE = 10;
    private static final int WORDS_COLOUR = 0xFFFFFFFF;
    private static final float LOWEST_SHOWN = 0.05F; // less than this reads 0.0
    private static final int TICKS_PER_SECOND = 20;

    private HudCounters() {
    }

    static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || minecraft.getDebugOverlay().showDebugScreen()) return;
        HudPayload shown = HudPayload.latest();
        int y = TOP;
        if (shown.forfeitTicks() > 0) {
            graphics.drawString(minecraft.font, line("hivecraft.hud.forfeit", time(shown.forfeitTicks()), ChatFormatting.GOLD), LEFT, y, WORDS_COLOUR);
            y += LINE;
        }
        if (shown.difficulty() >= LOWEST_SHOWN) {
            String value = String.format(Locale.ROOT, "%.1f", shown.difficulty());
            graphics.drawString(minecraft.font, line("hivecraft.hud.difficulty", value, ChatFormatting.LIGHT_PURPLE), LEFT, y, WORDS_COLOUR);
        }
    }

    /** A counter's line: its words in white, its number in the counter's own colour. */
    private static Component line(String key, String number, ChatFormatting colour) {
        return Component.translatable(key, Component.literal(number).withStyle(colour));
    }

    /** Ticks as hours, minutes and seconds of the game running: 1:05:09. */
    private static String time(long ticks) {
        long seconds = (ticks + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND;
        return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }
}

package com.whileytrue.hivecraft.client;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;

/**
 * A page of settings that scrolls: rows of one wide widget or two half-width ones, with headings and lines
 * of text between them. The same shape as the game's own options lists, which cannot be used here because
 * they only fit the game's options screens.
 */
class SettingsList extends ContainerObjectSelectionList<SettingsList.Row> {
    static final int WIDE = 310;
    static final int HALF = 150;

    /** The level of a setting with no sum behind it yet: shown as "?". */
    static final int NOT_MEASURED_LEVEL = -1;
    static final int[] IMPACT_COLOURS = {0x55FF55, 0xFFFF55, 0xFFAA00, 0xFF5555}; // Low, Moderate, High, Ultra-High
    private static final IntSupplier NOT_MEASURED = () -> NOT_MEASURED_LEVEL;
    private static final int NOT_MEASURED_COLOUR = 0x808080;

    /** Whether the sliders being added have their own impact beside them. One added while this is true and
     *  given no impact shows as not measured, "?". */
    boolean ratesSliders;
    private final Set<AbstractWidget> rated = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Component IMPACT_HEADING = Component.translatable("hivecraft.host.impact.heading");
    private AbstractWidget impactHeading; // the widget whose row has "Impact on Server" over the impacts
    private final Map<AbstractWidget, IntSupplier> impacts = new IdentityHashMap<>();

    private static final int GOLD = 0xFFFFAA00;
    private static final int SHACKLE = 0xFFB0B0B0;
    private static final int KEYHOLE = 0xFF3F2A00;
    private static final Component LOCKED = Component.translatable("hivecraft.host.locked");
    private final Set<AbstractWidget> unrated = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<AbstractWidget> locked = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<AbstractWidget, BooleanSupplier> glowing = new IdentityHashMap<>();
    private boolean boxing; // whether rows being added go inside a gold box
    private boolean boxOpened;

    SettingsList(Minecraft minecraft) {
        super(minecraft, 0, 0, 0, 25);
        this.centerListVertically = false;
    }

    @Override
    public int getRowWidth() {
        return WIDE;
    }

    /** The scrollbar at the right edge of the list, which is the screen's: not beside the rows, where the
     *  game puts it and a padlock would be under it. */
    @Override
    protected int getScrollbarPosition() {
        return this.getRight() - 6;
    }

    /** One widget across the row; a narrower one sits in the middle. */
    <T extends AbstractWidget> T add(T widget) {
        this.addRow(new Row(List.of(widget)));
        return widget;
    }

    /** Widgets side by side, 10 apart: two half-width ones, or any whose widths and gaps come to a row's. */
    void add(AbstractWidget... widgets) {
        this.addRow(new Row(List.of(widgets)));
    }

    private void addRow(Row row) {
        if (this.ratesSliders) row.widgets.stream().filter(widget -> widget instanceof AbstractSliderButton).forEach(this.rated::add);
        row.boxed = this.boxing;
        row.boxTop = this.boxing && !this.boxOpened;
        this.boxOpened = this.boxing;
        this.addEntry(row);
    }

    /** Rows added from here to boxEnd() are drawn inside one thin gold outline. */
    void boxStart() {
        this.boxing = true;
        this.boxOpened = false;
    }

    void boxEnd() {
        if (this.boxOpened) this.children().get(this.children().size() - 1).boxBottom = true;
        this.boxing = false;
    }

    /** A thin gold border around this widget, its brightness rising and falling, for as long as wanted is true. */
    void glow(AbstractWidget widget, BooleanSupplier wanted) {
        this.glowing.put(widget, wanted);
    }

    /** Empty space above the first row, in place of a whole empty row. */
    void spaceAbove(int height) {
        this.setRenderHeader(true, height);
    }

    /** What this widget's setting alone is predicted to cost, shown to the left of its row: 0 Low to
     *  3 Ultra-High, or NOT_MEASURED_LEVEL. Asked for again every time the row is drawn. */
    void impact(AbstractWidget widget, IntSupplier level) {
        this.impacts.put(widget, level);
    }

    /** "Impact on Server" to the left of this widget's row, over the impacts of the rows under it. */
    void impactHeading(AbstractWidget widget) {
        this.impactHeading = widget;
    }

    /** This widget's setting costs the server nothing worth rating: no impact beside it, not even "?". */
    void noImpact(AbstractWidget widget) {
        this.unrated.add(widget);
    }

    /** A padlock to the right of this widget's row: its setting cannot be changed once the game has started. */
    <T extends AbstractWidget> T lock(T widget) {
        this.locked.add(widget);
        return widget;
    }

    private IntSupplier impactOf(AbstractWidget widget) {
        if (this.unrated.contains(widget)) return null;
        IntSupplier level = this.impacts.get(widget);
        return level == null && this.rated.contains(widget) ? NOT_MEASURED : level;
    }

    static Component headingWords(Component words) {
        return words.copy().withStyle(ChatFormatting.YELLOW);
    }

    StringWidget heading(Component words) {
        return this.add(new StringWidget(WIDE, 20, headingWords(words), this.minecraft.font));
    }

    StringWidget text(Component words) {
        return this.add(new StringWidget(WIDE, 20, words, this.minecraft.font));
    }

    /** An empty row: breathing space. */
    void gap() {
        this.text(Component.empty());
    }

    class Row extends ContainerObjectSelectionList.Entry<Row> {
        private final List<AbstractWidget> widgets;
        boolean boxed;
        boolean boxTop;
        boolean boxBottom;

        Row(List<AbstractWidget> widgets) {
            this.widgets = widgets;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovering, float partialTick) {
            int rowLeft = SettingsList.this.getX() + SettingsList.this.getWidth() / 2 - WIDE / 2;
            int x = this.widgets.size() == 1 ? rowLeft + (WIDE - this.widgets.get(0).getWidth()) / 2 : rowLeft;
            for (AbstractWidget widget : this.widgets) {
                widget.setPosition(x, top);
                widget.render(graphics, mouseX, mouseY, partialTick);
                BooleanSupplier glow = SettingsList.this.glowing.get(widget);
                if (glow != null && glow.getAsBoolean()) {
                    // gold to pale gold and back, every second and a half
                    float bright = 0.5f + 0.5f * (float) Math.sin(net.minecraft.Util.getMillis() / 240.0);
                    int colour = 0xFF000000 | 0xFF << 16 | (int) (0xAA + bright * (0xF0 - 0xAA)) << 8 | (int) (bright * 0x90);
                    graphics.renderOutline(widget.getX() - 1, widget.getY() - 1, widget.getWidth() + 2, widget.getHeight() + 2, colour);
                }
                x += widget.getWidth() + 10;
            }
            if (this.boxed) { // a row is 25 high and drawn 2 down it: the sides of the box run the whole row
                int boxLeft = rowLeft - 5;
                int boxRight = rowLeft + WIDE + 5;
                int rowTop = top - 2;
                graphics.fill(boxLeft, rowTop, boxLeft + 1, rowTop + 25, GOLD);
                graphics.fill(boxRight - 1, rowTop, boxRight, rowTop + 25, GOLD);
                if (this.boxTop) graphics.fill(boxLeft, rowTop, boxRight, rowTop + 1, GOLD);
                if (this.boxBottom) graphics.fill(boxLeft, rowTop + 24, boxRight, rowTop + 25, GOLD);
            }
            IntSupplier impact = this.widgets.size() == 1 ? SettingsList.this.impactOf(this.widgets.get(0)) : null;
            if (impact != null) this.renderImpact(graphics, impact.getAsInt(), rowLeft - 6, top);
            if (SettingsList.this.impactHeading != null && this.widgets.contains(SettingsList.this.impactHeading)) this.renderImpactHeading(graphics, rowLeft - 6, top);
            if (this.widgets.stream().anyMatch(SettingsList.this.locked::contains)) this.renderLock(graphics, rowLeft + WIDE + 6, top + 5, mouseX, mouseY);
        }

        /** A padlock, 7 across and 9 down: a grey shackle over a gold body. Under the mouse it says why. */
        private void renderLock(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
            graphics.fill(x + 1, y, x + 6, y + 1, SHACKLE);
            graphics.fill(x + 1, y + 1, x + 2, y + 4, SHACKLE);
            graphics.fill(x + 5, y + 1, x + 6, y + 4, SHACKLE);
            graphics.fill(x, y + 4, x + 7, y + 9, GOLD);
            graphics.fill(x + 3, y + 6, x + 4, y + 8, KEYHOLE);
            boolean under = mouseX >= x - 2 && mouseX < x + 9 && mouseY >= y - 2 && mouseY < y + 11;
            if (under && SettingsList.this.minecraft.screen != null) SettingsList.this.minecraft.screen.setTooltipForNextRenderPass(LOCKED);
        }

        /** "Impact on Server", ending at right and sitting at the bottom of the row: on as many lines as
         *  the room to the left of the rows makes it. */
        private void renderImpactHeading(GuiGraphics graphics, int right, int top) {
            var font = SettingsList.this.minecraft.font;
            int room = right - SettingsList.this.getX() - 2;
            if (room < 30) return;
            var lines = font.split(IMPACT_HEADING, room);
            int y = top + 16 - lines.size() * font.lineHeight + 2;
            for (var line : lines) {
                graphics.drawString(font, line, right - font.width(line), y, 0xFFFFFF);
                y += font.lineHeight;
            }
        }

        /** The setting's own impact, ending at right: in words where there is room, else a square of its colour. */
        private void renderImpact(GuiGraphics graphics, int level, int right, int top) {
            var font = SettingsList.this.minecraft.font;
            boolean measured = level >= 0;
            Component words = Component.translatable(measured ? "hivecraft.host.impact." + level : "hivecraft.host.impact.unknown");
            int colour = measured ? IMPACT_COLOURS[level] : NOT_MEASURED_COLOUR;
            if (font.width(words) <= right - SettingsList.this.getX() - 2) {
                graphics.drawString(font, words, right - font.width(words), top + 6, colour);
            } else {
                graphics.fill(right - 6, top + 7, right, top + 13, 0xFF000000 | colour);
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return this.widgets;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return this.widgets;
        }
    }

    /** A page of a tabbed screen that is one SettingsList filling the page. */
    static class Page implements Tab {
        private final Component title;
        final SettingsList list;

        private final int below;

        Page(Component title, Minecraft minecraft) {
            this(title, minecraft, 0);
        }

        /** @param below room left under the list, for something the screen draws there itself */
        Page(Component title, Minecraft minecraft, int below) {
            this.title = title;
            this.list = new SettingsList(minecraft);
            this.below = below;
        }

        @Override
        public Component getTabTitle() {
            return this.title;
        }

        @Override
        public void visitChildren(Consumer<AbstractWidget> consumer) {
            consumer.accept(this.list);
        }

        @Override
        public void doLayout(ScreenRectangle area) {
            this.list.updateSizeAndPosition(area.width(), area.height() - this.below, area.top());
            this.list.setX(area.left());
        }
    }
}

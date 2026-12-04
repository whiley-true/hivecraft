package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.net.SettingsChangePayload;
import com.whileytrue.hivecraft.net.SettingsPayload;
import com.whileytrue.hivecraft.net.SettingsRequestPayload;
import com.whileytrue.hivecraft.world.Num;
import com.whileytrue.hivecraft.world.SystemSettings;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * HiveCraft Settings, from the game menu of a world being played: how its server is doing right now, and
 * the settings it runs with (SystemSettings), laid out as on the Config page of the app's Set up game page.
 *
 * Every player may read it. Only the host may change anything: the player whose own game is the server, or
 * an operator of level 4 on a server that runs on its own. The server decides who that is (LiveSettings);
 * for anyone else every slider is greyed out. The settings with a padlock cannot be changed by anyone once
 * the game has started.
 *
 * The screen asks the server once a second while it is open. What the host moves is sent a moment after it
 * was moved, not for every step of a slider being dragged.
 */
class GameSettingsScreen extends Screen {
    private static final int ASK_EVERY = 20; // ticks
    private static final int SEND_EVERY = 5; // ticks between sending what the host has moved
    private static final int TICK_MS = 50;

    private final Screen parent;
    private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private SettingsList list;
    private StringWidget now;
    private final Map<String, IntSlider> sliders = new HashMap<>();
    /** What the host has moved and the server has not been told yet, by id. */
    private final Map<String, Integer> moved = new LinkedHashMap<>();
    private int shown = -1; // SettingsPayload.received() as it was when this was last drawn from it
    private boolean laidOut; // whether the settings have been laid out, not only "asking"
    private int ticks;

    GameSettingsScreen(Screen parent) {
        super(Component.translatable("hivecraft.settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.layout = new HeaderAndFooterLayout(this); // init runs again when the settings arrive
        this.sliders.clear();
        this.layout.addTitleHeader(this.title, this.font);
        this.list = this.layout.addToContents(new SettingsList(this.minecraft));
        SettingsPayload from = SettingsPayload.latest();
        this.laidOut = from != null;
        if (from == null) {
            this.list.gap();
            this.now = this.list.text(Component.translatable("hivecraft.settings.asking"));
        } else {
            this.list.spaceAbove(12);
            this.now = this.list.text(nowWords(from));
            this.list.text(Component.translatable(from.host() ? "hivecraft.settings.host" : "hivecraft.settings.player"));
            this.list.text(Component.translatable("hivecraft.host.system.locks"));
            this.section("hivecraft.host.head.performance", SystemSettings.PERFORMANCE, from);
            this.section("hivecraft.host.head.computers", SystemSettings.COMPUTERS, from);
            this.section("hivecraft.host.head.teamLimits", SystemSettings.TEAM_LIMITS, from);
            this.row(SystemSettings.TURTLES_LOADING, from);
        }
        this.shown = SettingsPayload.received();
        this.layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(200).build());
        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
        PacketDistributor.sendToServer(SettingsRequestPayload.ASK);
    }

    private void section(String headingKey, List<Num> settings, SettingsPayload from) {
        this.list.heading(Component.translatable(headingKey));
        settings.forEach(setting -> this.row(setting, from));
    }

    /** One setting: a slider, greyed out for anyone but the host and for what is fixed, with a padlock
     *  beside what is fixed. */
    private void row(Num setting, SettingsPayload from) {
        int value = from.values().getOrDefault(setting.id(), setting.start());
        boolean fixed = SystemSettings.LOCKED.contains(setting);
        String key = "hivecraft.set." + setting.id();
        if (value == SettingsPayload.NONE) { // chunk-loading turtles are off altogether: there is no number
            Button none = Button.builder(Component.translatable(key + ".none"), button -> { }).width(SettingsList.WIDE).build();
            none.active = false;
            this.list.lock(this.list.add(none));
            return;
        }
        int steps = (setting.max() - setting.min()) / setting.step();
        IntSlider slider = new IntSlider(SettingsList.WIDE, 0, steps, (setting.nearest(value) - setting.min()) / setting.step(), step -> {
            int at = setting.min() + step * setting.step();
            return setting.zeroUnlimited() && at == 0 ? Component.translatable(key + ".off") : Component.translatable(key, worded(setting, at));
        }, step -> this.moved.put(setting.id(), setting.min() + step * setting.step()), Component.translatable(key + ".info"));
        slider.active = from.host() && !fixed;
        this.list.add(slider);
        if (fixed) this.list.lock(slider);
        this.sliders.put(setting.id(), slider);
    }

    /** How the server is doing: ticks a second and how long one takes, chunks loaded, memory. */
    private static Component nowWords(SettingsPayload from) {
        float perSecond = from.tickMs() <= TICK_MS ? 20 : 1000 / from.tickMs();
        return Component.translatable("hivecraft.settings.now", String.format(Locale.ROOT, "%.1f", perSecond), String.format(Locale.ROOT, "%.1f", from.tickMs()),
                String.format(Locale.ROOT, "%,d", from.chunks()), String.format(Locale.ROOT, "%.1f", from.usedMb() / 1024.0), String.format(Locale.ROOT, "%.1f", from.maxMb() / 1024.0));
    }

    @Override
    public void tick() {
        super.tick();
        this.ticks++;
        if (this.ticks % SEND_EVERY == 0) this.sendMoved();
        if (this.ticks % ASK_EVERY == 0) PacketDistributor.sendToServer(SettingsRequestPayload.ASK);
        SettingsPayload latest = SettingsPayload.latest();
        if (latest == null || this.shown == SettingsPayload.received()) return;
        this.shown = SettingsPayload.received();
        if (!this.laidOut) {
            this.rebuildWidgets();
            return;
        }
        this.now.setMessage(nowWords(latest));
        // the host's sliders are the host's own to move; anyone else's follow what the host does
        if (!latest.host()) {
            latest.values().forEach((id, value) -> {
                IntSlider slider = this.sliders.get(id);
                Num setting = SystemSettings.byId(id);
                if (slider != null && setting != null && value != SettingsPayload.NONE) slider.set((setting.nearest(value) - setting.min()) / setting.step());
            });
        }
    }

    private void sendMoved() {
        this.moved.forEach((id, value) -> PacketDistributor.sendToServer(new SettingsChangePayload(id, value)));
        this.moved.clear();
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        if (this.list != null) this.list.updateSize(this.width, this.layout);
    }

    @Override
    public void removed() {
        this.sendMoved(); // nothing the host moved is lost by closing straight after
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    /** A setting as it is shown: 2,500, or 1.5 where it is kept in tenths. */
    private static String worded(Num setting, int value) {
        return setting.divisor() > 1 ? String.format(Locale.ROOT, "%.1f", value / (double) setting.divisor()) : String.format(Locale.ROOT, "%,d", value);
    }
}

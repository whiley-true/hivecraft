package com.whileytrue.hivecraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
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
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/** One of the five teams of a game being set up: its name, its colour, its leader, the players a place is
 *  kept for, whether it may have a hive, its flag and its anthem. The Defeated team, the sixth, has only a
 *  name, a flag and an anthem. The flag and anthem are files on this computer until the world is
 *  created, when they are copied into it. Where its API answers is on the Network page, and whether it is
 *  in the game at all is the Teams slider's. */
class TeamScreen extends Screen {
    private final HostGameScreen setup;
    private final HostChoices choices;
    private final HostChoices.Team team;
    private static final int FLAG_MB = 1;
    private static final int ANTHEM_MB = 10;

    private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private Component problem;
    private EditBox name;

    TeamScreen(HostGameScreen setup, HostChoices choices, HostChoices.Team team) {
        super(team == choices.defeatedTeam ? Component.translatable("hivecraft.team.defeated.title")
                : Component.translatable("hivecraft.team.title", choices.teams.indexOf(team) + 1));
        this.setup = setup;
        this.choices = choices;
        this.team = team;
    }

    @Override
    protected void init() {
        this.layout = new HeaderAndFooterLayout(this); // init runs again when a file is chosen
        this.layout.addTitleHeader(this.title, this.font);
        LinearLayout rows = this.layout.addToContents(LinearLayout.vertical().spacing(6));

        Component nameLabel = Component.translatable("hivecraft.team.name");
        EditBox name = this.name = new EditBox(this.font, 308, 20, nameLabel);
        name.setMaxLength(32);
        name.setValue(this.team.name);
        name.setResponder(value -> this.team.name = value);
        rows.addChild(CommonLayouts.labeledElement(this.font, name, nameLabel));

        if (this.team != this.choices.defeatedTeam) this.playingTeamRows(rows);

        LinearLayout files = rows.addChild(LinearLayout.horizontal().spacing(10));
        files.addChild(Button.builder(Component.translatable("hivecraft.team.flag", fileName(this.team.flag)), button -> this.choose(true))
                .width(150).tooltip(Tooltip.create(Component.translatable("hivecraft.team.flag.info"))).build());
        files.addChild(Button.builder(Component.translatable("hivecraft.team.anthem", fileName(this.team.anthem)), button -> this.choose(false))
                .width(150).tooltip(Tooltip.create(Component.translatable("hivecraft.team.anthem.info"))).build());

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).build());

        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    /** What only a team that plays has: a colour, a leader, reserved places, and a hive or none. */
    private void playingTeamRows(LinearLayout rows) {
        LinearLayout who = rows.addChild(LinearLayout.horizontal().spacing(10));
        who.addChild(CycleButton.<ChatFormatting>builder(colour -> Component.literal(HostChoices.colourName(colour)).withStyle(colour))
                .withValues(HostChoices.COLOURS)
                .withInitialValue(this.team.colour)
                .create(0, 0, 150, 20, Component.translatable("hivecraft.team.colour"), (button, colour) -> {
                    // a name the host has not written is the colour's: "Red Team" becomes "Yellow Team"
                    boolean named = !this.team.name.isBlank() && !this.team.name.equals(defaultName(this.team.colour));
                    this.team.colour = colour;
                    if (!named) this.name.setValue(defaultName(colour));
                }));
        Component leaderLabel = Component.translatable("hivecraft.team.leader");
        EditBox leader = new EditBox(this.font, 148, 20, leaderLabel);
        leader.setMaxLength(32);
        leader.setHint(leaderLabel);
        leader.setValue(this.team.leader);
        leader.setResponder(value -> this.team.leader = value);
        leader.setTooltip(Tooltip.create(Component.translatable("hivecraft.team.leader.info")));
        who.addChild(leader);

        Component reservedLabel = Component.translatable("hivecraft.team.reserved");
        EditBox reserved = new EditBox(this.font, 308, 20, reservedLabel);
        reserved.setMaxLength(1000);
        reserved.setValue(this.team.reserved);
        reserved.setResponder(value -> this.team.reserved = value);
        rows.addChild(CommonLayouts.labeledElement(this.font, reserved, reservedLabel));

        rows.addChild(CycleButton.onOffBuilder(this.team.hive)
                .withTooltip(value -> Tooltip.create(Component.translatable("hivecraft.team.hive.info")))
                .create(0, 0, 310, 20, Component.translatable("hivecraft.team.hive"), (button, value) -> {
                    this.team.hive = value;
                    if (this.choices.hives < this.choices.hiveTeams()) this.choices.hives = this.choices.hiveTeams();
                }));
    }

    /** What a team of this colour is called until the host names it. */
    private static String defaultName(ChatFormatting colour) {
        return Component.translatable("hivecraft.team.default", HostChoices.colourName(colour)).getString();
    }

    private static Component fileName(Path file) {
        return file == null ? Component.translatable("hivecraft.team.none") : Component.literal(file.getFileName().toString());
    }

    /** Asks the computer's own file window for a flag (a PNG) or an anthem (an OGG). */
    private void choose(boolean flag) {
        String chosen;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer kinds = stack.mallocPointer(1);
            kinds.put(stack.UTF8(flag ? "*.png" : "*.ogg")).flip();
            chosen = TinyFileDialogs.tinyfd_openFileDialog(Component.translatable(flag ? "hivecraft.team.flag.choose" : "hivecraft.team.anthem.choose").getString(),
                    "", kinds, flag ? "PNG" : "OGG", false);
        }
        if (chosen != null) this.take(Path.of(chosen));
    }

    /** A file dropped on the screen: a PNG becomes the flag, an OGG the anthem. */
    @Override
    public void onFilesDrop(List<Path> files) {
        files.forEach(this::take);
    }

    private void take(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        boolean flag = name.endsWith(".png");
        if ((!flag && !name.endsWith(".ogg")) || !Files.isRegularFile(file)) {
            this.problem = Component.translatable("hivecraft.team.file.kind");
            return;
        }
        int mostMb = flag ? FLAG_MB : ANTHEM_MB;
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            size = Long.MAX_VALUE;
        }
        if (size > mostMb * 1024L * 1024L) {
            this.problem = Component.translatable("hivecraft.team.file.big", mostMb);
            return;
        }
        this.problem = null;
        if (flag) this.team.flag = file;
        else this.team.anthem = file;
        this.rebuildWidgets();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (this.problem != null) {
            graphics.drawCenteredString(this.font, this.problem, this.width / 2, this.height - this.layout.getFooterHeight() - 12, 0xFF5555);
        }
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
    }

    @Override
    public void onClose() {
        if (this.team.name.isBlank()) {
            this.team.name = this.team == this.choices.defeatedTeam ? Component.translatable("hivecraft.team.defeated.name").getString()
                    : defaultName(this.team.colour);
        }
        this.setup.reopen();
    }
}

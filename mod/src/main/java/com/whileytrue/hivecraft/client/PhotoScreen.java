package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.camera.Cameras;
import com.whileytrue.hivecraft.camera.Clips;
import com.whileytrue.hivecraft.camera.Photos;
import com.whileytrue.hivecraft.net.PhotoPayload;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;

/**
 * A photo or a clip just taken (Viewfinder), shown to its player: they may write a line under it, and then
 * save it to their reel in the app, save it and post it to the feed for every team at once, or throw it
 * away. The server says how that went, in chat. Closing the screen any other way throws it away. With the
 * camera still in the hand, the viewfinder opens again after.
 *
 * A photo can be drawn on first, and what is drawn is part of the photo that is saved:
 *
 *   Brush     drawn with the mouse held down, in the colour and size chosen
 *   Text      what is written in the box above the tools is put where the photo is clicked
 *   Sticker   a small picture (a smile, a heart, a star, a fire, a skull) is put where the photo is clicked
 *   Undo      takes back the last of these, up to UNDOS of them
 *
 * A clip plays over and over and cannot be drawn on.
 *
 * A saved photo is sent as a JPEG, a fifth of the size of the PNG the game would write (where this
 * computer cannot write one, the PNG is sent); a clip as its frames, each a JPEG, in one file (Clips),
 * which is always made small enough to send (packed).
 */
public final class PhotoScreen extends Screen {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "photo_taken");
    private static final float QUALITY = 0.85F;
    private static final float[] CLIP_QUALITIES = {0.6F, 0.45F, 0.3F, 0.2F, 0.12F}; // tried in turn until the clip is small enough to send
    private static final int UNDOS = 8;
    /** The colours to draw in, as alpha, red, green and blue. */
    private static final int[] COLOURS = {0xFFE24B4A, 0xFFF2C94C, 0xFF3B9C4A, 0xFF378ADD, 0xFFFFFFFF, 0xFF16161A};
    private static final int[] BRUSH = {2, 4, 8}, LETTERS = {20, 32, 48}, CELL = {4, 7, 11}; // by size: a brush's reach, a letter's height, a sticker's square
    private static final String[] SIZES = {"s", "m", "l"};
    private static final String[] STICKERS = {"smile", "heart", "star", "fire", "skull"};
    /** Each sticker, a letter to a square: y yellow, r red, o orange, w white, k dark; anything else is nothing. */
    private static final String[][] STICKER = {
            {"...yyyyy...", "..yyyyyyy..", ".yyyyyyyyy.", "yyykyyykyyy", "yyykyyykyyy", "yyyyyyyyyyy", "yykyyyyykyy", "yyykkkkkyyy", ".yyyyyyyyy.", "..yyyyyyy..", "...yyyyy..."},
            {"...........", "..rr...rr..", ".rrrr.rrrr.", "rrrrrrrrrrr", "rrrrrrrrrrr", "rrrrrrrrrrr", ".rrrrrrrrr.", "..rrrrrrr..", "...rrrrr...", "....rrr....", ".....r....."},
            {".....y.....", ".....y.....", "....yyy....", "yyyyyyyyyyy", ".yyyyyyyyy.", "..yyyyyyy..", "..yyyyyyy..", ".yyyy.yyyy.", ".yyy...yyy.", "yy.......yy", "..........."},
            {".....o.....", "....oo.....", "....ooo....", "...oooo.o..", "..oooooooo.", ".ooyyooooo.", ".ooyyyyooo.", ".oyyyyyyoo.", ".oyywwyyoo.", "..oywwyoo..", "...ooooo..."},
            {"..wwwwwww..", ".wwwwwwwww.", "wwwwwwwwwww", "wwkkwwwkkww", "wwkkwwwkkww", "wwwwwkwwwww", ".wwwwwwwww.", "..wwwwwww..", "..wkwkwkw..", "..wwwwwww..", "..........."},
    };

    private enum Tool { NONE, BRUSH, TEXT, STICKER }

    private final NativeImage photo; // what is shown, and for a photo what is saved
    private final List<NativeImage> frames; // a clip's; null for a photo
    private final String filter;
    private final boolean selfie;
    private final InteractionHand hand;
    private final Deque<NativeImage> undo = new ArrayDeque<>();
    private DynamicTexture texture;
    private EditBox caption, words;
    private String captionSoFar = "", wordsSoFar = "";
    private Tool tool = Tool.NONE;
    private int colour, size = 1, sticker;
    private boolean drawing, handedOver;
    private int lastX, lastY, playing;
    private long playedAt;
    private int left, top, shownWidth, shownHeight;

    public PhotoScreen(NativeImage photo, String filter, boolean selfie, InteractionHand hand) {
        this(photo, null, filter, selfie, hand);
    }

    private PhotoScreen(NativeImage photo, List<NativeImage> frames, String filter, boolean selfie, InteractionHand hand) {
        super(Component.translatable(frames == null ? "hivecraft.camera.photo.title" : "hivecraft.camera.clip.title"));
        this.photo = photo;
        this.frames = frames;
        this.filter = filter;
        this.selfie = selfie;
        this.hand = hand;
    }

    /** The screen for a clip: its frames, which it has from here on and closes. */
    public static PhotoScreen clip(List<NativeImage> frames, String filter, boolean selfie, InteractionHand hand) {
        NativeImage first = frames.get(0), shown = new NativeImage(first.getWidth(), first.getHeight(), false);
        shown.copyFrom(first);
        return new PhotoScreen(shown, frames, filter, selfie, hand);
    }

    @Override
    protected void init() {
        if (this.texture == null) {
            this.texture = new DynamicTexture(this.photo); // the texture has the picture from here on, and closes it
            this.minecraft.getTextureManager().register(TEXTURE, this.texture);
        }
        boolean editing = this.frames == null;
        int under = 70 + (editing ? 24 : 0) + (editing && this.tool == Tool.TEXT ? 24 : 0);
        int room = this.height - 30 - under;
        float scale = Math.min((this.width - 40) / (float) this.photo.getWidth(), room / (float) this.photo.getHeight());
        this.shownWidth = Math.max(1, Math.round(this.photo.getWidth() * scale));
        this.shownHeight = Math.max(1, Math.round(this.photo.getHeight() * scale));
        this.left = (this.width - this.shownWidth) / 2;
        this.top = 24 + (room - this.shownHeight) / 2;

        int across = Math.min(420, this.width - 40), x = (this.width - across) / 2, y = this.height - under + 8;
        if (editing && this.tool == Tool.TEXT) {
            this.words = new EditBox(this.font, x, y, across, 18, Component.translatable("hivecraft.camera.edit.words"));
            this.words.setMaxLength(40);
            this.words.setHint(Component.translatable("hivecraft.camera.edit.words"));
            this.words.setValue(this.wordsSoFar);
            this.words.setResponder(written -> this.wordsSoFar = written);
            this.addRenderableWidget(this.words);
            y += 24;
        } else {
            this.words = null;
        }
        if (editing) {
            int each = (across - 6 * 3) / 7;
            this.tool(Tool.BRUSH, "hivecraft.camera.edit.brush", x, y, each);
            this.tool(Tool.TEXT, "hivecraft.camera.edit.text", x + (each + 3), y, each);
            this.tool(Tool.STICKER, "hivecraft.camera.edit.sticker", x + 2 * (each + 3), y, each);
            this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.edit.sticker." + STICKERS[this.sticker]), button -> {
                this.sticker = (this.sticker + 1) % STICKERS.length;
                this.rebuildWidgets();
            }).bounds(x + 3 * (each + 3), y, each, 20).tooltip(Tooltip.create(Component.translatable("hivecraft.camera.edit.which"))).build()).active = this.tool == Tool.STICKER;
            this.addRenderableWidget(Button.builder(Component.empty(), button -> {
                this.colour = (this.colour + 1) % COLOURS.length;
            }).bounds(x + 4 * (each + 3), y, each, 20).tooltip(Tooltip.create(Component.translatable("hivecraft.camera.edit.colour"))).build());
            this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.edit.size." + SIZES[this.size]), button -> {
                this.size = (this.size + 1) % SIZES.length;
                this.rebuildWidgets();
            }).bounds(x + 5 * (each + 3), y, each, 20).tooltip(Tooltip.create(Component.translatable("hivecraft.camera.edit.size"))).build());
            this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.edit.undo"), button -> this.undo())
                    .bounds(x + 6 * (each + 3), y, across - 6 * (each + 3), 20).build()).active = !this.undo.isEmpty();
            y += 24;
        }
        this.caption = new EditBox(this.font, x, y, across, 18, Component.translatable("hivecraft.camera.photo.caption"));
        this.caption.setMaxLength(PhotoPayload.CAPTION);
        this.caption.setHint(Component.translatable("hivecraft.camera.photo.caption"));
        this.caption.setValue(this.captionSoFar);
        this.caption.setResponder(written -> this.captionSoFar = written);
        this.addRenderableWidget(this.caption);

        int third = (across - 8) / 3;
        y += 24;
        this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.photo.save"), button -> this.save(false)).bounds(x, y, third, 20)
                .tooltip(Tooltip.create(Component.translatable("hivecraft.camera.photo.save.says"))).build());
        this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.photo.post"), button -> this.save(true)).bounds(x + third + 4, y, third, 20)
                .tooltip(Tooltip.create(Component.translatable("hivecraft.camera.photo.post.says"))).build());
        this.addRenderableWidget(Button.builder(Component.translatable("hivecraft.camera.photo.discard"), button -> this.onClose()).bounds(x + 2 * (third + 4), y, third, 20).build());
    }

    /** A tool's button: the one in use cannot be pressed, which is how it shows. */
    private void tool(Tool which, String name, int x, int y, int width) {
        this.addRenderableWidget(Button.builder(Component.translatable(name), button -> {
            this.tool = which;
            this.rebuildWidgets();
        }).bounds(x, y, width, 20).tooltip(Tooltip.create(Component.translatable(name + ".says"))).build()).active = this.tool != which;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (this.frames != null && System.currentTimeMillis() - this.playedAt >= 1000 / Clips.FPS && this.texture != null) {
            this.playedAt = System.currentTimeMillis();
            this.playing = (this.playing + 1) % this.frames.size();
            this.photo.copyFrom(this.frames.get(this.playing));
            this.texture.upload();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 9, 0xFFFFFFFF);
        graphics.fill(this.left - 1, this.top - 1, this.left + this.shownWidth + 1, this.top + this.shownHeight + 1, 0xFFFFFFFF);
        graphics.blit(TEXTURE, this.left, this.top, this.shownWidth, this.shownHeight, 0, 0, this.photo.getWidth(), this.photo.getHeight(), this.photo.getWidth(), this.photo.getHeight());
        if (this.frames == null) { // the colour chosen, on its button
            int across = Math.min(420, this.width - 40), each = (across - 6 * 3) / 7, x = (this.width - across) / 2 + 4 * (each + 3);
            int y = this.caption.getY() - 24;
            graphics.fill(x + 5, y + 5, x + each - 5, y + 15, 0xFF000000);
            graphics.fill(x + 6, y + 6, x + each - 6, y + 14, COLOURS[this.colour]);
        } else {
            graphics.drawCenteredString(this.font, Component.translatable("hivecraft.camera.clip.length", String.format(java.util.Locale.ROOT, "%.1f", this.frames.size() / (float) Clips.FPS)),
                    this.width / 2, this.top + this.shownHeight + 4, 0xFFB0B0B0);
        }
    }

    // ---------------------------------------------------------------- drawing on a photo

    private boolean onPhoto(double x, double y) {
        return x >= this.left && x < this.left + this.shownWidth && y >= this.top && y < this.top + this.shownHeight;
    }

    private int pixelX(double x) {
        return (int) ((x - this.left) * this.photo.getWidth() / this.shownWidth);
    }

    private int pixelY(double y) {
        return (int) ((y - this.top) * this.photo.getHeight() / this.shownHeight);
    }

    /** Keeps the photo as it is now, to be gone back to. */
    private void keep() {
        NativeImage was = new NativeImage(this.photo.getWidth(), this.photo.getHeight(), false);
        was.copyFrom(this.photo);
        this.undo.push(was);
        if (this.undo.size() > UNDOS) this.undo.removeLast().close();
    }

    private void undo() {
        NativeImage was = this.undo.poll();
        if (was == null) return;
        this.photo.copyFrom(was);
        was.close();
        this.texture.upload();
        this.rebuildWidgets();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button != 0 || this.frames != null || this.tool == Tool.NONE || !this.onPhoto(x, y)) return false;
        if (this.tool == Tool.TEXT && this.wordsSoFar.isBlank()) return false;
        boolean first = this.undo.isEmpty();
        this.keep();
        int px = this.pixelX(x), py = this.pixelY(y);
        switch (this.tool) {
            case BRUSH -> {
                this.drawing = true;
                this.lastX = px;
                this.lastY = py;
                dab(this.photo, px, py, BRUSH[this.size], COLOURS[this.colour]);
            }
            case TEXT -> written(this.photo, this.wordsSoFar.trim(), px, py, LETTERS[this.size], COLOURS[this.colour]);
            case STICKER -> stuck(this.photo, STICKER[this.sticker], px, py, CELL[this.size]);
            default -> { }
        }
        this.texture.upload();
        if (first) this.rebuildWidgets(); // Undo can be pressed from now on
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double byX, double byY) {
        if (!this.drawing || button != 0) return super.mouseDragged(x, y, button, byX, byY);
        int px = this.pixelX(x), py = this.pixelY(y);
        int steps = Math.max(1, Math.max(Math.abs(px - this.lastX), Math.abs(py - this.lastY)));
        for (int step = 1; step <= steps; step++) {
            dab(this.photo, this.lastX + (px - this.lastX) * step / steps, this.lastY + (py - this.lastY) * step / steps, BRUSH[this.size], COLOURS[this.colour]);
        }
        this.lastX = px;
        this.lastY = py;
        this.texture.upload();
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        this.drawing = false;
        return super.mouseReleased(x, y, button);
    }

    /** One pixel of a picture, laid over what is there as strongly as its alpha says. Colours are alpha, red, green, blue. */
    static void put(NativeImage picture, int x, int y, int argb) {
        if (x < 0 || y < 0 || x >= picture.getWidth() || y >= picture.getHeight()) return;
        int alpha = argb >>> 24;
        if (alpha == 0) return;
        int under = picture.getPixelRGBA(x, y); // alpha, blue, green, red from the top
        int red = ((argb >> 16 & 0xFF) * alpha + (under & 0xFF) * (255 - alpha)) / 255;
        int green = ((argb >> 8 & 0xFF) * alpha + (under >> 8 & 0xFF) * (255 - alpha)) / 255;
        int blue = ((argb & 0xFF) * alpha + (under >> 16 & 0xFF) * (255 - alpha)) / 255;
        picture.setPixelRGBA(x, y, 0xFF000000 | blue << 16 | green << 8 | red);
    }

    /** A round dab of a brush. */
    static void dab(NativeImage picture, int cx, int cy, int reach, int argb) {
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                if (x * x + y * y <= reach * reach) put(picture, cx + x, cy + y, argb);
            }
        }
    }

    /** A sticker, its middle at a place: each of its squares is cell pixels across. */
    static void stuck(NativeImage picture, String[] rows, int cx, int cy, int cell) {
        int startY = cy - rows.length * cell / 2;
        for (int row = 0; row < rows.length; row++) {
            int startX = cx - rows[row].length() * cell / 2;
            for (int column = 0; column < rows[row].length(); column++) {
                int argb = switch (rows[row].charAt(column)) {
                    case 'y' -> 0xFFF2C94C;
                    case 'r' -> 0xFFE24B4A;
                    case 'o' -> 0xFFE8742A;
                    case 'w' -> 0xFFF4F4F4;
                    case 'k' -> 0xFF1C1C22;
                    default -> 0;
                };
                if (argb == 0) continue;
                for (int y = 0; y < cell; y++) {
                    for (int x = 0; x < cell; x++) put(picture, startX + column * cell + x, startY + row * cell + y, argb);
                }
            }
        }
    }

    /** Words, their middle at a place, in a colour with a dark edge so they read over anything. Drawn by
     *  the computer's own letters, not the game's: the game draws letters to the screen only. */
    static void written(NativeImage picture, String words, int cx, int cy, int height, int argb) {
        try {
            Font font = new Font(Font.SANS_SERIF, Font.BOLD, height);
            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            FontMetrics metrics = probe.createGraphics().getFontMetrics(font);
            int edge = Math.max(1, height / 14), width = metrics.stringWidth(words) + 2 * edge + 2, tall = metrics.getHeight() + 2 * edge + 2;
            BufferedImage drawn = new BufferedImage(Math.max(1, width), Math.max(1, tall), BufferedImage.TYPE_INT_ARGB);
            Graphics2D pen = drawn.createGraphics();
            pen.setFont(font);
            pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int baseX = edge + 1, baseY = edge + 1 + metrics.getAscent();
            boolean dark = (argb >> 16 & 0xFF) + (argb >> 8 & 0xFF) + (argb & 0xFF) < 180;
            pen.setColor(dark ? new java.awt.Color(0xF4F4F4) : new java.awt.Color(0x16161A));
            for (int y = -edge; y <= edge; y++) {
                for (int x = -edge; x <= edge; x++) pen.drawString(words, baseX + x, baseY + y);
            }
            pen.setColor(new java.awt.Color(argb, true));
            pen.drawString(words, baseX, baseY);
            pen.dispose();
            for (int y = 0; y < drawn.getHeight(); y++) {
                for (int x = 0; x < drawn.getWidth(); x++) put(picture, cx - drawn.getWidth() / 2 + x, cy - drawn.getHeight() / 2 + y, drawn.getRGB(x, y));
            }
        } catch (RuntimeException | LinkageError e) {
            HiveCraft.LOG_CAMERA.warn("HiveCraft could not write on a photo", e);
        }
    }

    // ---------------------------------------------------------------- saving

    private void save(boolean post) {
        String said = this.captionSoFar.trim();
        if (this.frames == null) {
            Viewfinder.send(jpeg(this.photo, QUALITY), said, this.filter, this.selfie, post);
        } else { // the frames are made into JPEGs off to one side, and are that work's to close from here on
            List<NativeImage> clip = this.frames;
            String look = this.filter;
            boolean wasSelfie = this.selfie;
            this.handedOver = true;
            CompletableFuture.supplyAsync(() -> packed(clip)).whenComplete((file, problem) -> {
                clip.forEach(NativeImage::close);
                Minecraft.getInstance().execute(() -> {
                    if (problem != null || file == null) { // it is always made to fit, so this is the computer failing to write a JPEG at all
                        HiveCraft.LOG_CAMERA.warn("HiveCraft could not make a clip to send", problem);
                        if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.displayClientMessage(Component.translatable("hivecraft.camera.clip.failed"), false);
                        return;
                    }
                    Viewfinder.send(file, said, look, wasSelfie, post);
                });
            });
        }
        this.onClose();
    }

    /** A clip's frames as one file, small enough to send. It is always made to fit: the frames are written
     *  smaller and smaller, and if the smallest is still too much, with every second frame left out, then
     *  two of every three, and so on, each time from the best again. So a clip that is too busy to send
     *  whole is sent rougher or jerkier, never thrown away. Null only where no frame can be written. */
    static byte[] packed(List<NativeImage> clip) {
        for (int every = 1; every <= clip.size(); every++) {
            List<NativeImage> kept = new ArrayList<>();
            for (int frame = 0; frame < clip.size(); frame += every) kept.add(clip.get(frame));
            int fps = Math.max(1, Math.round(Clips.FPS / (float) every));
            for (float quality : CLIP_QUALITIES) {
                List<byte[]> jpegs = new ArrayList<>();
                for (NativeImage frame : kept) {
                    byte[] jpeg = jpeg(frame, quality);
                    if (jpeg.length < 3 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) return null; // this computer writes no JPEGs
                    jpegs.add(jpeg);
                }
                byte[] file = Clips.pack(jpegs, fps, clip.get(0).getWidth(), clip.get(0).getHeight());
                if (file.length <= Photos.LARGEST) return file;
            }
        }
        return null;
    }

    /** A picture as a JPEG; as a PNG where this computer cannot write a JPEG. */
    static byte[] jpeg(NativeImage photo, float quality) {
        try {
            int width = photo.getWidth(), height = photo.getHeight();
            BufferedImage picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int pixel = photo.getPixelRGBA(x, y); // alpha, blue, green, red from the top
                    picture.setRGB(x, y, (pixel & 0xFF) << 16 | (pixel >> 8 & 0xFF) << 8 | pixel >> 16 & 0xFF);
                }
            }
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
                ImageWriteParam how = writer.getDefaultWriteParam();
                how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                how.setCompressionQuality(quality);
                writer.setOutput(out);
                writer.write(null, new IIOImage(picture, null, null), how);
            } finally {
                writer.dispose();
            }
            return bytes.toByteArray();
        } catch (IOException | RuntimeException | LinkageError e) {
            HiveCraft.LOG_CAMERA.warn("HiveCraft could not write a photo as a JPEG, so it is sent as a PNG", e);
            try {
                return photo.asByteArray();
            } catch (IOException again) {
                return new byte[0];
            }
        }
    }

    @Override
    public void removed() {
        if (this.texture != null) {
            this.minecraft.getTextureManager().release(TEXTURE); // closes the texture, and the picture shown with it
            this.texture = null;
        }
        this.undo.forEach(NativeImage::close);
        this.undo.clear();
        if (this.frames != null && !this.handedOver) this.frames.forEach(NativeImage::close);
        this.handedOver = true;
    }

    @Override
    public void onClose() {
        super.onClose();
        if (this.minecraft.player != null && Cameras.takesPhotos(this.minecraft.player.getItemInHand(this.hand))) Viewfinder.open(this.hand);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

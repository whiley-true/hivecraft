package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.camera.Cameras;
import com.whileytrue.hivecraft.camera.Clips;
import com.whileytrue.hivecraft.camera.Photos;
import com.whileytrue.hivecraft.camera.Selfies;
import com.whileytrue.hivecraft.net.PhotoPayload;
import com.whileytrue.hivecraft.net.SelfiePayload;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * A camera's viewfinder: what a player looks through once they use a digital camera or a selfie camera
 * (camera/Cameras), on their own game. It is no screen: the player still looks and walks about. While it
 * is open the game's own picture is all there is (no hotbar, no hand, no crosshair), with the viewfinder's
 * marks over it:
 *
 *   scroll            zooms, 1 to 8 times
 *   R                 the next filter (Photos.FILTERS). The viewfinder only tints the view to say which; the
 *                     photo itself gets the real one
 *   F                 flips between what the player sees and the player themself (the game's own view from
 *                     the front): a digital camera from the end of the arm that holds it (Cameras.ARM), a
 *                     selfie camera from the end of its stick
 *   up, down          in a selfie with a stick: how far out the stick is held, from the arm to the arm and
 *                     the stick's whole reach
 *   V                 photos or clips
 *   left click        takes the photo; for a clip, starts it, and stops it again
 *   right click, Esc  closes the viewfinder
 *
 * A photo is the game's picture as it stands with nothing drawn over it, made no wider than WIDEST pixels,
 * with the filter worked into it. It is shown to its player at once (PhotoScreen), who saves it to their
 * reel or throws it away; one that is saved goes to the server in pieces, a few a tick.
 *
 * A clip (camera/Clips) is the same picture taken ten times a second, each made no wider than Clips.WIDTH
 * pixels with the filter worked in, for ten seconds at most: it stops by itself then. It is shown to its
 * player as a photo is, playing over and over. A viewfinder closed while a clip is being taken throws
 * the clip away.
 *
 * The viewfinder closes when the camera leaves the hand, and when any other screen opens.
 *
 * While a selfie is being taken the server is told how far out the camera is held (net/SelfiePayload), and
 * the player is drawn holding it there: client/SelfieStick.
 *
 * The keys are the viewfinder's own while it is open: R, F, V, up and down do nothing else then, whatever
 * else has them (mixin/ViewfinderKeysMixin takes each where the game first hears of it), and nor do the
 * keys that would spoil a shot: the one that drops what is held, and the one that changes the view (Q and
 * F5 unless changed). Everything else works as ever: walking, sneaking, the hotbar, chat.
 */
public final class Viewfinder {
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "viewfinder");
    private static final int WIDEST = 854;
    private static final float MOST_ZOOM = 8;
    private static final double NEAREST = Cameras.ARM; // blocks: the closest a camera is held, at arm's length
    private static final int PIECES_A_TICK = 2;
    /** What each filter lays over the view to say it is on, as a colour with how strongly (ARGB); 0 = nothing. */
    private static final int[] TINTS = {0, 0x1CFF8A1E, 0x38808080, 0x3A6B4418, 0x12FF2E88, 0x3018FF50};

    private static boolean open;
    private static InteractionHand hand = InteractionHand.MAIN_HAND;
    private static boolean selfie;
    private static float zoom = 1;
    private static int filter;
    private static double held = NEAREST + Cameras.REACH[0]; // how far out the camera is held, in blocks
    private static CameraType before;
    private static boolean shoot; // a photo is to be taken of the next picture the game draws
    private static NativeImage taken; // a photo just taken, to be shown on the next tick
    private static boolean clips; // clips are taken, not photos
    private static java.util.List<NativeImage> clip; // the frames of the clip being taken; null = none is
    private static java.util.List<NativeImage> takenClip; // a clip just taken, to be shown on the next tick
    private static long clipBegan, nextFrame; // by the computer's own clock, in nanoseconds
    private static int flash;
    private static float told; // how far out the server was last told the camera is held for a selfie; 0 = no selfie
    private static final Queue<PhotoPayload> sending = new ArrayDeque<>();

    private Viewfinder() {
    }

    public static void register(IEventBus modBus) {
        Cameras.viewfinder = Viewfinder::open;
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(LAYER, Viewfinder::render));
        NeoForge.EVENT_BUS.addListener(Viewfinder::before);
        NeoForge.EVENT_BUS.addListener(Viewfinder::tick);
        NeoForge.EVENT_BUS.addListener(Viewfinder::layers);
        NeoForge.EVENT_BUS.addListener((RenderHandEvent event) -> {
            if (open) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ViewportEvent.ComputeFov event) -> {
            if (open) event.setFOV(event.getFOV() / zoom);
        });
        NeoForge.EVENT_BUS.addListener((CalculateDetachedCameraDistanceEvent event) -> {
            if (open && selfie) event.setDistance((float) within(held));
        });
        NeoForge.EVENT_BUS.addListener(Viewfinder::scrolled);
        NeoForge.EVENT_BUS.addListener(Viewfinder::clicked);
        NeoForge.EVENT_BUS.addListener(Viewfinder::pressed);
        NeoForge.EVENT_BUS.addListener(Viewfinder::screenOpening);
        NeoForge.EVENT_BUS.addListener(Viewfinder::drawn);
        SelfieStick.register();
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            close();
            sending.clear();
            told = 0;
            Selfies.forget();
            if (taken != null) taken.close();
            taken = null;
            if (takenClip != null) takenClip.forEach(NativeImage::close);
            takenClip = null;
        });
    }

    public static boolean isOpen() {
        return open;
    }

    /** How far out this game's own player holds their camera for a selfie just now, in blocks; 0 = they take none. */
    public static float selfieHeld() {
        return open && selfie ? (float) within(held) : 0;
    }

    /** The hand this game's own player's camera is in. */
    public static InteractionHand hand() {
        return hand;
    }

    private static ItemStack camera() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getItemInHand(hand);
    }

    private static boolean canSelfie() {
        return Cameras.takesPhotos(camera());
    }

    /** Whether the camera in hand is on a stick: without one a selfie is taken from arm's length and nowhere else. */
    private static boolean onStick() {
        return camera().is(Cameras.SELFIE_CAMERA.get());
    }

    /** How far out the camera is held as things stand: within what its stick reaches, or at arm's length with none. */
    private static double within(double far) {
        return Mth.clamp(far, NEAREST, Math.max(NEAREST, Cameras.furthest(camera())));
    }

    /** A player uses a camera: the viewfinder opens. Using it again while it is open does nothing. */
    public static void open(InteractionHand inHand) {
        Minecraft minecraft = Minecraft.getInstance();
        if (open || minecraft.player == null || minecraft.screen != null || !Cameras.takesPhotos(minecraft.player.getItemInHand(inHand))) return;
        hand = inHand;
        open = true;
        selfie = false;
        zoom = 1;
        shoot = false;
        before = minecraft.options.getCameraType();
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        held = within(held);
    }

    public static void close() {
        if (!open) return;
        open = false;
        shoot = false;
        if (clip != null) clip.forEach(NativeImage::close);
        clip = null;
        Minecraft minecraft = Minecraft.getInstance();
        if (before != null) minecraft.options.setCameraType(before);
        before = null;
    }

    private static void flip() {
        if (!canSelfie()) return;
        selfie = !selfie;
        Minecraft.getInstance().options.setCameraType(selfie ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
        held = within(held);
    }

    /** Before the game reads its keys each tick: a click that got through all the same does nothing while the viewfinder is open. */
    private static void before(ClientTickEvent.Pre event) {
        if (!open) return;
        Minecraft minecraft = Minecraft.getInstance();
        while (minecraft.options.keyDrop.consumeClick()) { }
        while (minecraft.options.keyTogglePerspective.consumeClick()) { }
        while (minecraft.options.keyAttack.consumeClick()) { }
    }

    /** Whether a key is the viewfinder's just now, and so goes no further (mixin/ViewfinderKeysMixin): one of its own,
     *  which it acts on here, or one that would spoil a shot, which does nothing. */
    public static boolean takes(int key, int action) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!open || minecraft.screen != null) return false;
        boolean own = key == InputConstants.KEY_R || key == InputConstants.KEY_F || key == InputConstants.KEY_V || key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN;
        boolean spoils = minecraft.options.keyDrop.getKey().getValue() == key || minecraft.options.keyTogglePerspective.getKey().getValue() == key;
        if (!own && !spoils) return false;
        if (own && (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT && (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN))) key(key);
        return true;
    }

    private static void key(int key) {
        if (key == InputConstants.KEY_R) {
            filter = (filter + 1) % Photos.FILTERS.size();
        } else if (key == InputConstants.KEY_F) {
            flip();
        } else if (key == InputConstants.KEY_V && clip == null) {
            clips = !clips;
        } else if (selfie && onStick() && (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN)) {
            held = within(held + (key == InputConstants.KEY_UP ? 1 : -1));
        }
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        for (int sent = 0; sent < PIECES_A_TICK && !sending.isEmpty() && minecraft.getConnection() != null; sent++) PacketDistributor.sendToServer(sending.poll());
        if (flash > 0) flash--;
        // the server hears how far out the camera is held for a selfie, to show the players near (camera/Selfies)
        if (minecraft.getConnection() == null) {
            told = 0;
        } else if (selfieHeld() != told) {
            told = selfieHeld();
            PacketDistributor.sendToServer(new SelfiePayload(told));
        }
        if (takenClip != null && minecraft.screen == null) {
            java.util.List<NativeImage> frames = takenClip;
            takenClip = null;
            boolean wasSelfie = selfie;
            InteractionHand was = hand;
            close();
            minecraft.setScreen(PhotoScreen.clip(frames, Photos.FILTERS.get(filter), wasSelfie, was));
            return;
        }
        if (taken != null && minecraft.screen == null) {
            NativeImage photo = taken;
            taken = null;
            boolean wasSelfie = selfie;
            InteractionHand was = hand;
            close();
            minecraft.setScreen(new PhotoScreen(photo, Photos.FILTERS.get(filter), wasSelfie, was));
            return;
        }
        if (open && (minecraft.player == null || !minecraft.player.isAlive() || !Cameras.takesPhotos(camera()) || selfie && !canSelfie())) close();
    }

    /** While the viewfinder is open nothing of the game's own is drawn over its picture. */
    private static void layers(RenderGuiLayerEvent.Pre event) {
        if (open && !event.getName().equals(LAYER)) event.setCanceled(true);
    }

    private static void scrolled(InputEvent.MouseScrollingEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!open || minecraft.screen != null) return;
        double by = event.getScrollDeltaY();
        if (by != 0) zoom = Mth.clamp(zoom * (by > 0 ? 1.15F : 1 / 1.15F), 1, MOST_ZOOM);
        event.setCanceled(true);
    }

    private static void clicked(InputEvent.MouseButton.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!open || minecraft.screen != null || event.getAction() != GLFW.GLFW_PRESS) return;
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (clip != null) {
                finishClip();
            } else if (clips && takenClip == null) {
                clip = new java.util.ArrayList<>();
                clipBegan = nextFrame = System.nanoTime();
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4F));
            } else if (taken == null && !clips) {
                shoot = true;
            }
            event.setCanceled(true);
        } else if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            close();
            event.setCanceled(true);
        }
    }

    private static void pressed(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        // only reached where the key was not taken first (mixin/ViewfinderKeysMixin): then it is acted on here, late, with whatever else has it
        if (!open || minecraft.screen != null || event.getAction() != GLFW.GLFW_PRESS) return;
        key(event.getKey());
    }

    /** Esc closes the viewfinder and not the game; any other screen closes it and opens. */
    private static void screenOpening(ScreenEvent.Opening event) {
        if (!open || event.getNewScreen() == null) return;
        if (event.getNewScreen() instanceof PauseScreen) event.setCanceled(true);
        close();
    }

    /** The game has drawn its picture and nothing over it yet: a photo that was asked for is taken of it now. */
    private static void drawn(RenderGuiEvent.Pre event) {
        if (open && clip != null) frame();
        if (!open || !shoot) return;
        shoot = false;
        Minecraft minecraft = Minecraft.getInstance();
        try (NativeImage whole = Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
            int width = Math.min(WIDEST, whole.getWidth());
            int height = Math.max(1, Math.round(whole.getHeight() * (width / (float) whole.getWidth())));
            NativeImage photo = new NativeImage(width, height, false);
            whole.resizeSubRectTo(0, 0, whole.getWidth(), whole.getHeight(), photo);
            filtered(photo, Photos.FILTERS.get(filter));
            taken = photo;
            flash = 4;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.SPYGLASS_USE, 1.6F));
        } catch (RuntimeException e) {
            HiveCraft.LOG_CAMERA.warn("HiveCraft could not take a photo", e);
        }
    }

    /** A clip is being taken: when the next frame is due it is taken of the game's picture, and the clip stops itself when it is full. */
    private static void frame() {
        long now = System.nanoTime();
        if (now < nextFrame) return;
        nextFrame += 1_000_000_000L / Clips.FPS;
        if (nextFrame < now) nextFrame = now; // the game fell behind: the frames missed are not made up
        try (NativeImage whole = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            int width = Math.min(Clips.WIDTH, whole.getWidth());
            int height = Math.max(1, Math.round(whole.getHeight() * (width / (float) whole.getWidth())));
            NativeImage small = new NativeImage(width, height, false);
            whole.resizeSubRectTo(0, 0, whole.getWidth(), whole.getHeight(), small);
            filtered(small, Photos.FILTERS.get(filter));
            clip.add(small);
        } catch (RuntimeException e) {
            HiveCraft.LOG_CAMERA.warn("HiveCraft could not take a frame of a clip", e);
        }
        if (clip.size() >= Clips.MOST_FRAMES || now - clipBegan >= Clips.SECONDS * 1_000_000_000L) finishClip();
    }

    /** The clip being taken stops, and is shown to its player; one with no frame in it is nothing. */
    private static void finishClip() {
        java.util.List<NativeImage> frames = clip;
        clip = null;
        if (frames == null) return;
        if (frames.isEmpty()) return;
        takenClip = frames;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
    }

    /** Works a filter into a photo. */
    public static void filtered(NativeImage photo, String name) {
        if (name.equals("none")) return;
        for (int y = 0; y < photo.getHeight(); y++) {
            for (int x = 0; x < photo.getWidth(); x++) {
                int pixel = photo.getPixelRGBA(x, y); // the bytes are alpha, blue, green, red from the top
                int[] rgb = filter(name, pixel & 0xFF, pixel >> 8 & 0xFF, pixel >> 16 & 0xFF);
                photo.setPixelRGBA(x, y, 0xFF000000 | rgb[2] << 16 | rgb[1] << 8 | rgb[0]);
            }
        }
    }

    /** One pixel through a filter: red, green and blue, each 0 to 255. */
    public static int[] filter(String name, int red, int green, int blue) {
        float r = red, g = green, b = blue;
        float light = 0.299F * r + 0.587F * g + 0.114F * b;
        switch (name) {
            case "warm" -> {
                r = r * 1.10F + 8;
                g = g * 1.02F;
                b = b * 0.86F;
            }
            case "mono" -> r = g = b = light;
            case "sepia" -> {
                float sr = 0.393F * r + 0.769F * g + 0.189F * b, sg = 0.349F * r + 0.686F * g + 0.168F * b, sb = 0.272F * r + 0.534F * g + 0.131F * b;
                r = sr;
                g = sg;
                b = sb;
            }
            case "vivid" -> {
                r = (light + (r - light) * 1.4F - 128) * 1.08F + 128;
                g = (light + (g - light) * 1.4F - 128) * 1.08F + 128;
                b = (light + (b - light) * 1.4F - 128) * 1.08F + 128;
            }
            case "night" -> {
                r = light * 0.25F;
                g = light * 1.05F + 12;
                b = light * 0.30F;
            }
            default -> { }
        }
        return new int[] {Mth.clamp(Math.round(r), 0, 255), Mth.clamp(Math.round(g), 0, 255), Mth.clamp(Math.round(b), 0, 255)};
    }

    /** A photo its player has kept goes to the server, in pieces. */
    static void send(byte[] picture, String caption, String filterName, boolean wasSelfie, boolean post) {
        sending.addAll(Arrays.asList(PhotoPayload.pieces(picture, caption, filterName, wasSelfie, post)));
    }

    private static void chip(GuiGraphics graphics, Font font, String words, int x, int y, boolean right) {
        int width = font.width(words) + 8;
        int left = right ? x - width : x;
        graphics.fill(left, y, left + width, y + 13, 0xB0101014);
        graphics.drawString(font, words, left + 4, y + 3, 0xFFFFFFFF, false);
    }

    /** The viewfinder's marks, over the game's picture. Not drawn in the picture a photo is taken of: that is taken first. */
    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        if (flash > 0) graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), (flash * 0x30) << 24 | 0xFFFFFF);
        if (!open || minecraft.options.hideGui) return;
        Font font = minecraft.font;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        if (TINTS[filter] != 0) graphics.fill(0, 0, width, height, TINTS[filter]);
        // the frame: a corner at each corner
        int edge = 10, arm = 18, white = 0xD0FFFFFF;
        for (int corner = 0; corner < 4; corner++) {
            int x = corner % 2 == 0 ? edge : width - edge, y = corner < 2 ? edge : height - edge;
            int across = corner % 2 == 0 ? arm : -arm, down = corner < 2 ? arm : -arm;
            graphics.fill(Math.min(x, x + across), y, Math.max(x, x + across), y + 1, white);
            graphics.fill(x, Math.min(y, y + down), x + 1, Math.max(y, y + down), white);
        }
        chip(graphics, font, Component.translatable(clips ? "hivecraft.camera.mode.clip" : "hivecraft.camera.mode.photo").getString(), 18, 18, false);
        if (clip != null) {
            String seconds = String.format(java.util.Locale.ROOT, "%.1f", (System.nanoTime() - clipBegan) / 1_000_000_000.0);
            String words = Component.translatable("hivecraft.camera.recording", seconds, Clips.SECONDS).getString();
            int across = font.width(words) + 20, at = (width - across) / 2;
            graphics.fill(at, 18, at + across, 31, 0xB0101014);
            graphics.fill(at + 4, 22, at + 10, 28, 0xFFE24B4A);
            graphics.drawString(font, words, at + 14, 21, 0xFFFFFFFF, false);
        }
        chip(graphics, font, Component.translatable("hivecraft.camera.zoom", String.format(java.util.Locale.ROOT, "%.1f", zoom)).getString(), 18, 34, false);
        chip(graphics, font, Component.translatable("hivecraft.camera.filter", Component.translatable("hivecraft.camera.filter." + Photos.FILTERS.get(filter))).getString(), 18, 50, false);
        if (canSelfie()) {
            chip(graphics, font, Component.translatable(selfie ? "hivecraft.camera.flip.back" : "hivecraft.camera.flip.selfie").getString(), width - 18, 18, true);
            if (selfie && onStick()) {
                chip(graphics, font, Component.translatable("hivecraft.camera.stick", String.format(java.util.Locale.ROOT, "%.0f", within(held)), String.format(java.util.Locale.ROOT, "%.0f", Cameras.furthest(camera()))).getString(), width - 18, 34, true);
            } else if (selfie) {
                chip(graphics, font, Component.translatable("hivecraft.camera.arm").getString(), width - 18, 34, true);
            }
        }
        chip(graphics, font, Component.translatable("hivecraft.camera.keys").getString(), 18, height - 31, false);
        chip(graphics, font, Component.translatable("hivecraft.camera.keys.shoot").getString(), width - 18, height - 31, true);
        // the shutter: a ring in the middle of the foot
        int cx = width / 2, cy = height - 26;
        graphics.fill(cx - 9, cy - 9, cx + 9, cy + 9, 0xE0FFFFFF);
        graphics.fill(cx - 7, cy - 7, cx + 7, cy + 7, 0xFF16161A);
        graphics.fill(cx - 5, cy - 5, cx + 5, cy + 5, clip != null ? 0xFFE24B4A : clips ? 0xE0E24B4A : 0xE0FFFFFF);
    }
}

package com.whileytrue.hivecraft.camera;

import com.whileytrue.hivecraft.net.PhotoPayload;
import com.whileytrue.hivecraft.world.WorldStart;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The photos and clips players take, on the server: a player's game sends each in pieces (net/PhotoPayload), they are
 * put together here, and the whole photo is handed to the app with the world's pairing key
 * (PUT /api/game/pairing/reel/{player}), which keeps it in that player's reel and, where the player chose
 * Save and post, puts it on the feed if they may post now. The player is told how it went, from the app's
 * answer. The server keeps none.
 *
 * What a game sends is only taken from a player who carries a camera, one photo at a time and no sooner
 * than a second after their last; it has to be a JPEG or PNG picture, or a clip (Clips), of LARGEST bytes
 * at most, with a filter the mod knows. Anything else is dropped. A world with no link to the app takes no photos, and
 * says so.
 */
public final class Photos {
    public static final int LARGEST = 3 * 1024 * 1024; // a clip; a photo is a tenth of it
    /** The filters, as the app names them too (backend/app/social.py). */
    public static final List<String> FILTERS = List.of("none", "warm", "mono", "sepia", "vivid", "night");
    private static final int APART = 20; // ticks between one photo and the next from a player

    private static final class Half {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        String caption = "", filter = "none";
        int next;
    }

    /** A whole photo, with what its first piece said of it. */
    public record Whole(byte[] picture, String caption, String filter, boolean selfie, boolean post) {
        /** "image/jpeg" or "image/png" for a photo, Clips.TYPE for a clip, or null where it is none of them. */
        public String type() {
            byte[] p = this.picture;
            if (p.length > 3 && (p[0] & 0xFF) == 0xFF && (p[1] & 0xFF) == 0xD8 && (p[2] & 0xFF) == 0xFF) return "image/jpeg";
            if (p.length > 8 && (p[0] & 0xFF) == 0x89 && p[1] == 'P' && p[2] == 'N' && p[3] == 'G') return "image/png";
            if (Clips.frames(p) > 0) return Clips.TYPE;
            return null;
        }
    }

    private static final Map<UUID, Half> coming = new HashMap<>();
    private static final Map<UUID, Integer> last = new HashMap<>();

    private Photos() {
    }

    /** A piece of a photo from a player's game. A whole photo is handed to the app. */
    public static void piece(ServerPlayer player, PhotoPayload piece) {
        int tick = player.server.getTickCount();
        if (piece.part() == 0 && tick - last.getOrDefault(player.getUUID(), -APART) < APART) return;
        Whole whole = add(player.getUUID(), piece);
        if (whole == null) return;
        last.put(player.getUUID(), tick);
        if (!Cameras.carries(player) || whole.type() == null) return;
        if (!WorldStart.linked()) {
            player.displayClientMessage(Component.translatable("hivecraft.camera.no_app"), true);
            return;
        }
        java.util.UUID id = player.getUUID();
        net.minecraft.server.MinecraftServer server = player.server;
        WorldStart.upload(path(player.getGameProfile().getName(), whole) + where(player) + seen(player, whole.selfie()), whole.picture(), whole.type(), answer -> server.execute(() -> {
            ServerPlayer still = server.getPlayerList().getPlayer(id);
            if (still != null) still.displayClientMessage(said(answer, whole.post()), false);
        }));
    }

    /** What a player is told of a photo, from the app's answer to it (null = the app did not take it). */
    public static Component said(String answer, boolean post) {
        try {
            com.google.gson.JsonObject taken = com.google.gson.JsonParser.parseString(answer == null ? "" : answer).getAsJsonObject();
            if (!taken.has("id")) throw new IllegalStateException();
            if (!post) return Component.translatable("hivecraft.camera.saved");
            if (taken.has("posted") && taken.get("posted").getAsBoolean()) return Component.translatable("hivecraft.camera.posted");
            return Component.translatable("hivecraft.camera.not_posted", taken.has("why") ? taken.get("why").getAsString() : "");
        } catch (RuntimeException e) {
            return Component.translatable("hivecraft.camera.not_saved");
        }
    }

    /** Where on the app a photo is handed over, with what is said of it. */
    public static String path(String player, Whole whole) {
        return "/api/game/pairing/reel/" + player + "?caption=" + URLEncoder.encode(whole.caption(), StandardCharsets.UTF_8).replace("+", "%20")
                + "&filter=" + whole.filter() + "&selfie=" + whole.selfie() + (whole.post() ? "&post=true" : "");
    }

    /** Where a photo's player stands, as the app is told it with the photo: kept for its record of the game, and shown nowhere else. */
    public static String where(net.minecraft.world.entity.Entity player) {
        return "&dimension=" + URLEncoder.encode(player.level().dimension().location().toString(), StandardCharsets.UTF_8)
                + "&x=" + player.getBlockX() + "&y=" + player.getBlockY() + "&z=" + player.getBlockZ();
    }

    /** The players a photo shows, as the app is told them with it ("&seen=Alex,Blaze"; nothing where it shows none): those
     *  within 48 blocks whom its player can see and looks towards, within 40 degrees; for a selfie its player, and those
     *  behind them or right beside them, since the camera looks back from in front. Kept for the app's record of the game. */
    public static String seen(ServerPlayer player, boolean selfie) {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (selfie) names.add(player.getGameProfile().getName());
        net.minecraft.world.phys.Vec3 look = player.getLookAngle();
        for (ServerPlayer other : player.serverLevel().players()) {
            if (other == player || other.isSpectator() || other.isInvisible() || other.distanceToSqr(player) > 48 * 48 || !player.hasLineOfSight(other)) continue;
            if (inFrame(look, other.getEyePosition().subtract(player.getEyePosition()), selfie)) names.add(other.getGameProfile().getName());
        }
        return names.isEmpty() ? "" : "&seen=" + String.join(",", names);
    }

    /** Whether something this way from a camera's player is in its picture, given where the player looks. */
    public static boolean inFrame(net.minecraft.world.phys.Vec3 look, net.minecraft.world.phys.Vec3 to, boolean selfie) {
        double far = to.length();
        if (far < 0.01) return true;
        double along = look.normalize().dot(to.scale(1 / far)); // 1 = straight ahead, -1 = straight behind
        return selfie ? along < -0.64 || far <= 4 : along > 0.766;
    }

    /** Puts a piece with the ones before it. The whole photo once its last piece is in; null until then, and for a piece that does not fit. */
    public static Whole add(UUID player, PhotoPayload piece) {
        if (piece.parts() < 1 || piece.parts() > LARGEST / PhotoPayload.PIECE + 1 || piece.part() < 0 || piece.part() >= piece.parts()
                || piece.bytes().length > PhotoPayload.PIECE || piece.caption().length() > PhotoPayload.CAPTION) {
            coming.remove(player);
            return null;
        }
        if (piece.part() == 0) {
            if (!FILTERS.contains(piece.filter())) return null;
            Half begun = new Half();
            begun.caption = piece.caption();
            begun.filter = piece.filter();
            coming.put(player, begun);
        }
        Half half = coming.get(player);
        if (half == null || half.next != piece.part()) { // out of order, or a piece of a photo never begun
            coming.remove(player);
            return null;
        }
        half.bytes.writeBytes(piece.bytes());
        half.next++;
        if (half.next < piece.parts()) return null;
        coming.remove(player);
        return new Whole(half.bytes.toByteArray(), half.caption, half.filter, piece.selfie(), piece.post());
    }

    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        coming.remove(event.getEntity().getUUID());
        last.remove(event.getEntity().getUUID());
    }
}

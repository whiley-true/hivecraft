package com.whileytrue.hivecraft.camera;

import com.whileytrue.hivecraft.net.SelfiePayload;
import com.whileytrue.hivecraft.net.SelfieShownPayload;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Who is taking a selfie, and how far out they hold their camera: what lets every player see a selfie
 * stick as long as its player has it just now (client/SelfieStick draws it).
 *
 * A player's game says how far out its camera is held whenever that changes (net/SelfiePayload, from
 * client/Viewfinder), and 0 when the selfie is over. The server keeps it no further out than the camera
 * in that player's hand reaches ({@link #allowed}), and tells every player who can see them
 * (net/SelfieShownPayload), and each who comes to see them later. It is over, whatever their game says,
 * once they hold no camera, die or leave.
 */
public final class Selfies {
    /** On the server: how far out each player taking a selfie holds their camera, in blocks. */
    private static final Map<UUID, Float> HELD = new HashMap<>();
    /** On a player's game: the same of the other players it has been told of. */
    private static final Map<UUID, Float> SHOWN = new ConcurrentHashMap<>();

    private Selfies() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (event.getEntity() instanceof ServerPlayer watcher && event.getTarget() instanceof ServerPlayer seen) {
                PacketDistributor.sendToPlayer(watcher, new SelfieShownPayload(seen.getUUID(), HELD.getOrDefault(seen.getUUID(), 0F)));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && HELD.containsKey(player.getUUID())) set(player, HELD.get(player.getUUID()));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) set(player, 0);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> HELD.clear());
    }

    /** The camera a player holds: in the main hand first, as that is the one a use opens. Empty with none. */
    public static ItemStack camera(Player player) {
        for (InteractionHand hand : InteractionHand.values()) {
            if (Cameras.takesPhotos(player.getItemInHand(hand))) return player.getItemInHand(hand);
        }
        return ItemStack.EMPTY;
    }

    /** The hand a player's camera is in; the main hand with none. */
    public static InteractionHand hand(Player player) {
        return !Cameras.takesPhotos(player.getMainHandItem()) && Cameras.takesPhotos(player.getOffhandItem()) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    /** How far out a player may hold their camera, of what their game asks: within what the camera in their hand
     *  reaches, and 0 (no selfie) with no camera, or once they are dead. */
    public static float allowed(Player player, float asked) {
        ItemStack camera = camera(player);
        if (!(asked > 0) || camera.isEmpty() || !player.isAlive()) return 0;
        return (float) Mth.clamp(asked, Cameras.ARM, Cameras.furthest(camera));
    }

    /** A player's game says how far out its camera is held. */
    public static void asked(ServerPlayer player, SelfiePayload payload) {
        set(player, payload.held());
    }

    private static void set(ServerPlayer player, float asked) {
        float held = allowed(player, asked);
        Float before = held > 0 ? HELD.put(player.getUUID(), held) : HELD.remove(player.getUUID());
        if ((before == null ? 0 : before) != held) PacketDistributor.sendToPlayersTrackingEntity(player, new SelfieShownPayload(player.getUUID(), held));
    }

    /** On a player's game: the server says how far out another player holds their camera. */
    public static void shown(SelfieShownPayload payload) {
        if (payload.held() > 0) SHOWN.put(payload.player(), payload.held());
        else SHOWN.remove(payload.player());
    }

    /** On a player's game: how far out another player holds their camera, as the server last said; 0 = no selfie. */
    public static float shown(UUID player) {
        return SHOWN.getOrDefault(player, 0F);
    }

    /** On a player's game: it has left its world, and what it was told there is nothing now. */
    public static void forget() {
        SHOWN.clear();
    }
}

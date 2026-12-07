package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The server tells a player's game the waypoints set for them in the app (world/AppWaypoints): all of
 * them, each time they change, as JSON: "waypoints", a list of {name, rgb, dimension, x, y, z, icon,
 * category}, the deaths shown to the player among them, and "waystones_hidden", the ids of the waystones
 * the player has hidden (since mod 2.74.0; a bare list of waypoints before). The game shows them in its
 * JourneyMap (client/WaypointShower), in place of those it was told before.
 */
public record WaypointsPayload(String json) implements CustomPacketPayload {
    public static final int LONGEST = 100_000;
    public static final Type<WaypointsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "waypoints"));
    public static final StreamCodec<ByteBuf, WaypointsPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(LONGEST), WaypointsPayload::json, WaypointsPayload::new);

    /** What this client was last told and has not shown yet; the client's tick takes it. */
    private static volatile WaypointsPayload waiting;

    public static void setWaiting(WaypointsPayload payload) {
        waiting = payload;
    }

    /** What is waiting, once: null when there is nothing, or it has been taken. */
    public static WaypointsPayload take() {
        WaypointsPayload taken = waiting;
        waiting = null;
        return taken;
    }

    @Override
    public Type<WaypointsPayload> type() {
        return TYPE;
    }
}

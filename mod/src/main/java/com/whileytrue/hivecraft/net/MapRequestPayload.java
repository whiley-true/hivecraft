package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The server asks a player's game for its map (world/MapPull): the tiles of that player's JourneyMap that
 * have changed since their game last sent any, or with {@code everything} all of them. The game answers
 * with MapTilePayloads (client/MapSender).
 */
public record MapRequestPayload(boolean everything) implements CustomPacketPayload {
    public static final Type<MapRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "map_request"));
    public static final StreamCodec<ByteBuf, MapRequestPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, MapRequestPayload::everything, MapRequestPayload::new);

    /** The request this client was last sent and has not answered yet; the client's tick takes it. */
    private static volatile MapRequestPayload waiting;

    public static void setWaiting(MapRequestPayload payload) {
        waiting = payload;
    }

    /** The request waiting, once: null when there is none, or it has been taken. */
    public static MapRequestPayload take() {
        MapRequestPayload taken = waiting;
        waiting = null;
        return taken;
    }

    @Override
    public Type<MapRequestPayload> type() {
        return TYPE;
    }
}

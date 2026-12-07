package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A piece of one tile of a player's JourneyMap, on its way from their game to the server (world/MapPull).
 * A tile is a PNG picture 512 blocks square, bigger than a game may send the server in one piece, so it
 * goes in pieces of PIECE bytes at most, in order.
 *
 * @param dimension JourneyMap's folder for the dimension: "overworld"
 * @param kind      which of the player's maps the tile is of, as JourneyMap names its folder: "day", or "topo"
 *                  for the topography map (since 2.67.0)
 * @param x         the tile's place: it covers blocks x*512 to x*512+511
 * @param part      which piece this is, from 0
 * @param parts     how many pieces the tile is in
 */
public record MapTilePayload(String dimension, String kind, int x, int z, int part, int parts, byte[] bytes) implements CustomPacketPayload {
    public static final int PIECE = 24000;
    public static final Type<MapTilePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "map_tile"));
    private static final StreamCodec<ByteBuf, String> DIMENSION = ByteBufCodecs.stringUtf8(40), KIND = ByteBufCodecs.stringUtf8(8);
    private static final StreamCodec<ByteBuf, byte[]> BYTES = ByteBufCodecs.byteArray(PIECE);
    // written out by hand: StreamCodec.composite takes six fields at most
    public static final StreamCodec<ByteBuf, MapTilePayload> CODEC = StreamCodec.of(
            (buffer, tile) -> {
                DIMENSION.encode(buffer, tile.dimension());
                KIND.encode(buffer, tile.kind());
                ByteBufCodecs.VAR_INT.encode(buffer, tile.x());
                ByteBufCodecs.VAR_INT.encode(buffer, tile.z());
                ByteBufCodecs.VAR_INT.encode(buffer, tile.part());
                ByteBufCodecs.VAR_INT.encode(buffer, tile.parts());
                BYTES.encode(buffer, tile.bytes());
            },
            buffer -> new MapTilePayload(DIMENSION.decode(buffer), KIND.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer), BYTES.decode(buffer)));

    @Override
    public Type<MapTilePayload> type() {
        return TYPE;
    }
}

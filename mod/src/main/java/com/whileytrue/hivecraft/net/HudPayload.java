package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * What the counters in the corner of a player's screen show, sent by the server once a second.
 *
 * @param forfeitTicks ticks left for a team to found its hive, the whole time until the players are let
 *                     go; 0 = no counter (no limit was set, or the time is up)
 * @param difficulty   the mobs' difficulty; below 0 = no counter, because it has not begun to rise
 */
public record HudPayload(long forfeitTicks, float difficulty) implements CustomPacketPayload {
    public static final HudPayload NOTHING = new HudPayload(0, -1);
    public static final Type<HudPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "hud"));
    public static final StreamCodec<ByteBuf, HudPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, HudPayload::forfeitTicks,
            ByteBufCodecs.FLOAT, HudPayload::difficulty,
            HudPayload::new);

    /** The last one this client was sent; the screen draws from it. */
    private static volatile HudPayload latest = NOTHING;

    public static HudPayload latest() {
        return latest;
    }

    public static void setLatest(HudPayload payload) {
        latest = payload;
    }

    @Override
    public Type<HudPayload> type() {
        return TYPE;
    }
}

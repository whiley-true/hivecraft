package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The System settings of the world being played and how its server is doing right now, sent to a player
 * whose game asked (SettingsRequestPayload) or asked for a change (SettingsChangePayload).
 *
 * @param values the settings by id (SystemSettings), each the whole number it is kept as: 15 for 1.5 where
 *               it is kept in tenths. NONE for chunk-loading turtles per team when turtles may load none
 * @param host   whether this player may change them
 * @param tickMs how long a tick takes at the moment, in milliseconds: over 50 and the game runs slow
 * @param chunks chunks loaded, in every dimension
 * @param usedMb memory the server is using
 * @param maxMb  memory the server may use
 */
public record SettingsPayload(Map<String, Integer> values, boolean host, float tickMs, int chunks, int usedMb, int maxMb) implements CustomPacketPayload {
    public static final int NONE = -1;
    public static final Type<SettingsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "settings"));
    public static final StreamCodec<ByteBuf, SettingsPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.<ByteBuf, String, Integer, Map<String, Integer>>map(LinkedHashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT), SettingsPayload::values,
            ByteBufCodecs.BOOL, SettingsPayload::host,
            ByteBufCodecs.FLOAT, SettingsPayload::tickMs,
            ByteBufCodecs.VAR_INT, SettingsPayload::chunks,
            ByteBufCodecs.VAR_INT, SettingsPayload::usedMb,
            ByteBufCodecs.VAR_INT, SettingsPayload::maxMb,
            SettingsPayload::new);

    /** The last one this client was sent, or null; the settings screen draws from it. */
    private static volatile SettingsPayload latest;
    private static volatile int received;

    public static SettingsPayload latest() {
        return latest;
    }

    /** How many have come: a screen that remembers the count knows when there is a newer one. */
    public static int received() {
        return received;
    }

    public static void setLatest(SettingsPayload payload) {
        latest = payload;
        received++;
    }

    @Override
    public Type<SettingsPayload> type() {
        return TYPE;
    }
}

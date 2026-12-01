package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A player's game asks the server for the settings and how it is doing: answered with a SettingsPayload.
 *  The HiveCraft Settings screen asks once a second while it is open. Any player may. */
public record SettingsRequestPayload() implements CustomPacketPayload {
    public static final SettingsRequestPayload ASK = new SettingsRequestPayload();
    public static final Type<SettingsRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "settings_request"));
    public static final StreamCodec<ByteBuf, SettingsRequestPayload> CODEC = StreamCodec.unit(ASK);

    @Override
    public Type<SettingsRequestPayload> type() {
        return TYPE;
    }
}

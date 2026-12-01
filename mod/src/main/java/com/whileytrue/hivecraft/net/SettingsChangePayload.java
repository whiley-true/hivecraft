package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The host's game asks the server to change one System setting. The server decides whether the player is
 * the host and whether the setting may still be changed (LiveSettings), and answers with a SettingsPayload
 * either way.
 *
 * @param id    the setting (SystemSettings)
 * @param value the whole number it is kept as: 15 for 1.5 where it is kept in tenths
 */
public record SettingsChangePayload(String id, int value) implements CustomPacketPayload {
    public static final Type<SettingsChangePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "settings_change"));
    public static final StreamCodec<ByteBuf, SettingsChangePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, SettingsChangePayload::id,
            ByteBufCodecs.VAR_INT, SettingsChangePayload::value,
            SettingsChangePayload::new);

    @Override
    public Type<SettingsChangePayload> type() {
        return TYPE;
    }
}

package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The server tells a player's game how far out another player holds their camera for a selfie
 * (camera/Selfies), so that it can draw their stick as long as that (client/SelfieStick).
 *
 * @param player whose camera it is
 * @param held   how far from them it is held, in blocks; 0 = they are taking no selfie
 */
public record SelfieShownPayload(UUID player, float held) implements CustomPacketPayload {
    public static final Type<SelfieShownPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "selfie_shown"));
    public static final StreamCodec<ByteBuf, SelfieShownPayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SelfieShownPayload::player, ByteBufCodecs.FLOAT, SelfieShownPayload::held, SelfieShownPayload::new);

    @Override
    public Type<SelfieShownPayload> type() {
        return TYPE;
    }
}

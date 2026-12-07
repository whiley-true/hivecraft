package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A player's game tells the server how far out they hold their camera for a selfie (client/Viewfinder), so
 * that the players near them can be shown it (camera/Selfies): sent when it changes.
 *
 * @param held how far from the player the camera is held, in blocks; 0 = no selfie is being taken
 */
public record SelfiePayload(float held) implements CustomPacketPayload {
    public static final Type<SelfiePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "selfie"));
    public static final StreamCodec<ByteBuf, SelfiePayload> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, SelfiePayload::held, SelfiePayload::new);

    @Override
    public Type<SelfiePayload> type() {
        return TYPE;
    }
}

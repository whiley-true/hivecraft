package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * What a held player is told they are waiting for (world/WorldStart): the app, the world being made, the
 * players still to come, a team. It is sent once a second while they are held and drawn by their own game
 * above the hotbar (client/HudCounters), over as many lines as it takes: the game's own line there is one
 * line and no more, and runs off both sides of a narrow window.
 */
public record HoldPayload(Component words) implements CustomPacketPayload {
    public static final Type<HoldPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "hold"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HoldPayload> CODEC = StreamCodec.composite(
            ComponentSerialization.TRUSTED_STREAM_CODEC, HoldPayload::words, HoldPayload::new);
    /** How long the words stay once the last of them came: a held player is sent them every second. */
    public static final long SHOWN_MILLIS = 3000;

    private static volatile HoldPayload latest;
    private static volatile long at;

    public static void setLatest(HoldPayload payload) {
        latest = payload;
        at = System.currentTimeMillis();
    }

    /** The words to draw now, or null: none came in the last few seconds. */
    public static Component showing() {
        HoldPayload shown = latest;
        return shown == null || System.currentTimeMillis() - at > SHOWN_MILLIS ? null : shown.words();
    }

    @Override
    public Type<HoldPayload> type() {
        return TYPE;
    }
}

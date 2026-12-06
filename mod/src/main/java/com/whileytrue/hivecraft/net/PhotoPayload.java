package com.whileytrue.hivecraft.net;

import com.whileytrue.hivecraft.HiveCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A piece of a photo a player has taken with a camera, on its way from their game to the server
 * (camera/Photos), which hands the whole of it to the app for their reel. A photo is a JPEG or PNG picture,
 * bigger than a game may send the server in one piece, so it goes in pieces of PIECE bytes at most, in
 * order. A player sends one photo at a time.
 *
 * @param part    which piece this is, from 0
 * @param parts   how many pieces the photo is in
 * @param caption what the player wrote under it (CAPTION letters at most); read from the first piece
 * @param filter  the filter it was taken with, as client/Viewfinder names them; read from the first piece
 * @param selfie  whether it was taken from the end of a selfie stick; read from the last piece
 * @param post    whether it is to be put on the app's feed as well as in the reel; read from the last piece
 */
public record PhotoPayload(int part, int parts, String caption, String filter, boolean selfie, boolean post, byte[] bytes) implements CustomPacketPayload {
    public static final int PIECE = 24000;
    public static final int CAPTION = 100;
    public static final Type<PhotoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "photo"));
    private static final StreamCodec<ByteBuf, String> CAPTION_CODEC = ByteBufCodecs.stringUtf8(CAPTION), FILTER_CODEC = ByteBufCodecs.stringUtf8(20);
    private static final StreamCodec<ByteBuf, byte[]> BYTES_CODEC = ByteBufCodecs.byteArray(PIECE);
    /** Written out by hand: it has one field more than the game's own way of putting a codec together takes. */
    public static final StreamCodec<ByteBuf, PhotoPayload> CODEC = StreamCodec.of(
            (buffer, piece) -> {
                ByteBufCodecs.VAR_INT.encode(buffer, piece.part());
                ByteBufCodecs.VAR_INT.encode(buffer, piece.parts());
                CAPTION_CODEC.encode(buffer, piece.caption());
                FILTER_CODEC.encode(buffer, piece.filter());
                ByteBufCodecs.BOOL.encode(buffer, piece.selfie());
                ByteBufCodecs.BOOL.encode(buffer, piece.post());
                BYTES_CODEC.encode(buffer, piece.bytes());
            },
            buffer -> new PhotoPayload(ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer), CAPTION_CODEC.decode(buffer), FILTER_CODEC.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), BYTES_CODEC.decode(buffer)));

    /** Cuts a photo into the pieces it is sent in. */
    public static PhotoPayload[] pieces(byte[] picture, String caption, String filter, boolean selfie, boolean post) {
        int parts = Math.max(1, (picture.length + PIECE - 1) / PIECE);
        PhotoPayload[] pieces = new PhotoPayload[parts];
        for (int part = 0; part < parts; part++) {
            pieces[part] = new PhotoPayload(part, parts, part == 0 ? caption : "", part == 0 ? filter : "", selfie, post,
                    java.util.Arrays.copyOfRange(picture, part * PIECE, Math.min(picture.length, (part + 1) * PIECE)));
        }
        return pieces;
    }

    @Override
    public Type<PhotoPayload> type() {
        return TYPE;
    }
}

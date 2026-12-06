package com.whileytrue.hivecraft.camera;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * A clip: a short video a player takes with a camera, as its frames, each a JPEG picture, one after
 * another in one file. A game has nothing that writes a real video, and a browser plays this as well: the
 * app's Social page draws the frames one by one (frontend ClipPlayer.vue), and the app reads the first for
 * a clip's picture (backend/app/social.py). All three read the same file:
 *
 *   4 bytes   "HCV1"
 *   1 byte    frames a second
 *   2 bytes   how many frames
 *   2 bytes   how wide a frame is, in pixels
 *   2 bytes   how tall
 *   then for each frame: 4 bytes, how long its JPEG is, and the JPEG
 *
 * Numbers are written big end first. A clip is FPS frames a second for SECONDS seconds at most, WIDTH
 * pixels wide.
 */
public final class Clips {
    public static final int FPS = 10;
    public static final int SECONDS = 10;
    public static final int MOST_FRAMES = FPS * SECONDS;
    public static final int WIDTH = 427;
    public static final String TYPE = "application/vnd.hivecraft.clip";
    private static final byte[] MAGIC = {'H', 'C', 'V', '1'};
    private static final int HEAD = 11;

    private Clips() {
    }

    /** Puts a clip's frames into one file. */
    public static byte[] pack(List<byte[]> jpegs, int fps, int width, int height) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.write(MAGIC);
            out.writeByte(fps);
            out.writeShort(jpegs.size());
            out.writeShort(width);
            out.writeShort(height);
            for (byte[] jpeg : jpegs) {
                out.writeInt(jpeg.length);
                out.write(jpeg);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e); // writing to memory does not fail
        }
        return bytes.toByteArray();
    }

    /** How many frames a clip has; -1 where the bytes are no clip, or not a whole one. */
    public static int frames(byte[] clip) {
        if (clip.length < HEAD || clip[0] != MAGIC[0] || clip[1] != MAGIC[1] || clip[2] != MAGIC[2] || clip[3] != MAGIC[3]) return -1;
        ByteBuffer in = ByteBuffer.wrap(clip);
        in.position(4);
        int fps = in.get() & 0xFF, count = in.getShort() & 0xFFFF;
        in.getShort();
        in.getShort();
        if (fps < 1 || fps > 30 || count < 1 || count > MOST_FRAMES) return -1;
        for (int frame = 0; frame < count; frame++) {
            if (in.remaining() < 4) return -1;
            int length = in.getInt();
            if (length < 3 || length > in.remaining()) return -1;
            in.position(in.position() + length);
        }
        return in.remaining() == 0 ? count : -1;
    }
}

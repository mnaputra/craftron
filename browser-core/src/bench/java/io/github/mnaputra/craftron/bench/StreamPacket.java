package io.github.mnaputra.craftron.bench;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Message between the host and a viewer over TCP: length, type, and body.
 *
 * @param sequence  number of the frame or audio packet
 * @param baseIndex how many frames others depend on were sent up to this one, see {@link KeyframeGate}
 * @param ptsUs     capture time in microseconds, on one clock for video and audio
 */
record StreamPacket(Type type, int sequence, int baseIndex, long ptsUs, boolean keyframe, int layer, byte[] body) {
    static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int HEADER = 1 + 4 + 4 + 8 + 1 + 1;

    enum Type {
        /** JSON the viewer needs before the first frame. */
        CONFIG,
        VIDEO,
        AUDIO,
        /** The viewer shows a frame; the body is its {@link Thumbnail}. */
        SHOWN,
        /** The viewer cannot continue without a keyframe. */
        NEED_KEYFRAME,
        /** JSON with counters of the viewer. */
        STATS,
        /** Ends the viewer process. */
        STOP
    }

    static StreamPacket text(Type type, String json) {
        return new StreamPacket(type, 0, 0, 0, false, 0, json.getBytes(StandardCharsets.UTF_8));
    }

    String text() {
        return new String(body, StandardCharsets.UTF_8);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(HEADER + body.length);
        out.writeByte(type.ordinal());
        out.writeInt(sequence);
        out.writeInt(baseIndex);
        out.writeLong(ptsUs);
        out.writeBoolean(keyframe);
        out.writeByte(layer);
        out.write(body);
        out.flush();
    }

    /** @throws IOException also for sizes and types that this format does not have */
    static StreamPacket read(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < HEADER || length > HEADER + MAX_BODY) {
            throw new IOException("Invalid packet length " + length);
        }
        int type = in.readUnsignedByte();
        if (type >= Type.values().length) {
            throw new IOException("Unknown packet type " + type);
        }
        int sequence = in.readInt();
        int baseIndex = in.readInt();
        long ptsUs = in.readLong();
        boolean keyframe = in.readBoolean();
        int layer = in.readUnsignedByte();
        byte[] body = new byte[length - HEADER];
        in.readFully(body);
        return new StreamPacket(Type.values()[type], sequence, baseIndex, ptsUs, keyframe, layer, body);
    }
}

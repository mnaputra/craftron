package io.github.mnaputra.craftron.bench;

import java.io.DataInputStream;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

/** The server side of RFC 6455, as far as one page of our own needs it. */
final class WebSocketFrames {
    static final int TEXT = 1;
    static final int BINARY = 2;
    static final int CLOSE = 8;
    private static final int CONTINUATION = 0;
    private static final VarHandle LONGS = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);
    private static final int MAX_MESSAGE = 16 * 1024 * 1024;

    record Message(int opcode, byte[] data) {
        String text() {
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private WebSocketFrames() {}

    static String acceptKey(String clientKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(
                    (clientKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void unmask(byte[] data, int mask) {
        long wide = (long) mask << 32 | mask & 0xFFFFFFFFL;
        int i = 0;
        for (; i + 8 <= data.length; i += 8) { // Pictures are large
            LONGS.set(data, i, (long) LONGS.get(data, i) ^ wide);
        }
        for (; i < data.length; i++) {
            data[i] ^= (byte) (mask >> 24 - 8 * (i & 3));
        }
    }

    /** Servers send without a mask, so the payload can follow as it is. */
    static ByteBuffer header(int opcode, int length) {
        ByteBuffer header = ByteBuffer.allocate(10).put((byte) (0x80 | opcode));
        if (length < 126) {
            header.put((byte) length);
        } else if (length < 65536) {
            header.put((byte) 126).putShort((short) length);
        } else {
            header.put((byte) 127).putLong(length);
        }
        return header.flip();
    }

    /**
     * Reads one message from a client. Pings are skipped, which is fine because browsers never send any.
     */
    static Message read(DataInputStream in) throws IOException {
        int opcode = 0;
        byte[] message = new byte[0];
        while (true) {
            int first = in.readUnsignedByte();
            int second = in.readUnsignedByte();
            long length = second & 0x7F;
            if (length == 126) {
                length = in.readUnsignedShort();
            } else if (length == 127) {
                length = in.readLong();
            }
            if ((second & 0x80) == 0 || length < 0 || message.length + length > MAX_MESSAGE) {
                throw new IOException("Invalid WebSocket frame");
            }
            int mask = in.readInt();
            byte[] data = new byte[(int) length];
            in.readFully(data);
            unmask(data, mask);
            int frameOpcode = first & 0x0F;
            if (frameOpcode == CLOSE) {
                return new Message(CLOSE, data);
            }
            if (frameOpcode > CLOSE) {
                continue;
            }
            if (frameOpcode != CONTINUATION) {
                opcode = frameOpcode;
                message = data;
            } else {
                int start = message.length;
                message = Arrays.copyOf(message, start + data.length);
                System.arraycopy(data, 0, message, start, data.length);
            }
            if ((first & 0x80) != 0) {
                return new Message(opcode, message);
            }
        }
    }
}

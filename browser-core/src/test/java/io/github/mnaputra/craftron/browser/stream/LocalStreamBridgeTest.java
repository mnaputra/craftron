package io.github.mnaputra.craftron.browser.stream;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class LocalStreamBridgeTest {

    private static void writeClientFrame(DataOutputStream out, boolean fin, int opcode, byte[] payload, int mask) throws IOException {
        out.writeByte((fin ? 0x80 : 0x00) | (opcode & 0x0F));
        if (payload.length < 126) {
            out.writeByte(0x80 | payload.length);
        } else if (payload.length < 65536) {
            out.writeByte(0x80 | 126);
            out.writeShort(payload.length);
        } else {
            out.writeByte(0x80 | 127);
            out.writeLong(payload.length);
        }
        out.writeInt(mask);
        byte[] masked = new byte[payload.length];
        for (int i = 0; i < payload.length; i++) {
            masked[i] = (byte) (payload[i] ^ (mask >> (24 - 8 * (i & 3))));
        }
        out.write(masked);
    }

    @Test
    void reassemblesFragmented720pI420BinaryWebSocketMessage() throws IOException {
        int totalBytes = 12 + StreamI420.byteCount(1280, 720); // 1,382,412 bytes
        byte[] expected = new byte[totalBytes];
        new Random(42).nextBytes(expected);

        ByteArrayOutputStream wire = new ByteArrayOutputStream(totalBytes + 512);
        DataOutputStream out = new DataOutputStream(wire);
        int chunkSize = 131_072; // Matches Chromium's 128 KiB WebSocket fragment size
        for (int offset = 0, part = 0; offset < expected.length; offset += chunkSize, part++) {
            int len = Math.min(chunkSize, expected.length - offset);
            byte[] slice = new byte[len];
            System.arraycopy(expected, offset, slice, 0, len);
            boolean fin = (offset + len >= expected.length);
            int opcode = (part == 0) ? LocalStreamBridge.OPCODE_BINARY : 0;
            writeClientFrame(out, fin, opcode, slice, 0x1A2B3C4D + part);
        }

        LocalStreamBridge.WsMessage msg = LocalStreamBridge.readWebSocketMessage(
                new DataInputStream(new ByteArrayInputStream(wire.toByteArray())), null);
        assertNotNull(msg);
        assertEquals(LocalStreamBridge.OPCODE_BINARY, msg.opcode());
        assertArrayEquals(expected, msg.data());
    }

    @Test
    void readsUnfragmentedMaskedTextMessage() throws IOException {
        byte[] expected = "{\"ready\":true}".getBytes();
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        writeClientFrame(new DataOutputStream(wire), true, LocalStreamBridge.OPCODE_TEXT, expected, 0x55AA1234);

        LocalStreamBridge.WsMessage msg = LocalStreamBridge.readWebSocketMessage(
                new DataInputStream(new ByteArrayInputStream(wire.toByteArray())), null);
        assertNotNull(msg);
        assertEquals(LocalStreamBridge.OPCODE_TEXT, msg.opcode());
        assertArrayEquals(expected, msg.data());
    }

    @Test
    void reusesScratchBufferAcrossMultipleFragmentedMessages() throws IOException {
        int len = 12 + StreamI420.byteCount(854, 480);
        byte[] frame1 = new byte[len];
        byte[] frame2 = new byte[len];
        Random rng = new Random(7);
        rng.nextBytes(frame1);
        rng.nextBytes(frame2);

        ByteArrayOutputStream wire = new ByteArrayOutputStream(len * 2 + 1024);
        DataOutputStream out = new DataOutputStream(wire);
        int chunkSize = 131_072;
        for (int f = 0; f < 2; f++) {
            byte[] src = f == 0 ? frame1 : frame2;
            for (int offset = 0, part = 0; offset < src.length; offset += chunkSize, part++) {
                int partLen = Math.min(chunkSize, src.length - offset);
                byte[] slice = new byte[partLen];
                System.arraycopy(src, offset, slice, 0, partLen);
                boolean fin = (offset + partLen >= src.length);
                writeClientFrame(out, fin, part == 0 ? LocalStreamBridge.OPCODE_BINARY : 0, slice, 0x33445566 + f + part);
            }
        }

        DataInputStream in = new DataInputStream(new ByteArrayInputStream(wire.toByteArray()));
        LocalStreamBridge.ReusableBytes scratch = new LocalStreamBridge.ReusableBytes();
        assertEquals(LocalStreamBridge.OPCODE_BINARY, LocalStreamBridge.readWebSocketMessageInto(in, null, scratch));
        byte[] backingAfterFirst = scratch.data;
        assertEquals(len, scratch.length);
        assertArrayEquals(frame1, java.util.Arrays.copyOf(scratch.data, scratch.length));

        assertEquals(LocalStreamBridge.OPCODE_BINARY, LocalStreamBridge.readWebSocketMessageInto(in, null, scratch));
        org.junit.jupiter.api.Assertions.assertSame(backingAfterFirst, scratch.data, "Buffer must be reused across frames");
        assertEquals(len, scratch.length);
        assertArrayEquals(frame2, java.util.Arrays.copyOf(scratch.data, scratch.length));
    }
}

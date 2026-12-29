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
}

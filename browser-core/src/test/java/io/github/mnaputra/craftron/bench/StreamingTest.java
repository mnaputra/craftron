package io.github.mnaputra.craftron.bench;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamingTest {
    private static DataInputStream input(byte[] data) {
        return new DataInputStream(new ByteArrayInputStream(data));
    }

    @Test
    void packetsSurviveTheWay() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        StreamPacket sent = new StreamPacket(StreamPacket.Type.VIDEO, 70_000, 40_000, 9_876_543_210L, true, 1, new byte[] {1, 2, 3});
        sent.write(new DataOutputStream(bytes));
        StreamPacket.text(StreamPacket.Type.STATS, "{\"a\":\"é\"}").write(new DataOutputStream(bytes));
        DataInputStream in = input(bytes.toByteArray());
        StreamPacket received = StreamPacket.read(in);
        assertArrayEquals(sent.body(), received.body());
        assertEquals(sent, new StreamPacket(received.type(), received.sequence(), received.baseIndex(), received.ptsUs(),
                received.keyframe(), received.layer(), sent.body()));
        assertEquals("{\"a\":\"é\"}", StreamPacket.read(in).text());
    }

    @Test
    void rejectsDamagedPackets() {
        for (int length : new int[] {-1, 0, 18, Integer.MAX_VALUE}) {
            assertThrows(IOException.class, () -> StreamPacket.read(input(ByteBuffer.allocate(64).putInt(length).array())));
        }
        assertThrows(IOException.class, () -> StreamPacket.read(input(ByteBuffer.allocate(64).putInt(19).put((byte) 99).array())));
        assertThrows(IOException.class, () -> StreamPacket.read(input(ByteBuffer.allocate(30).putInt(1000).array())));
    }

    @Test
    void waitsForAKeyframeAfterLosingAFrameOthersNeed() {
        KeyframeGate gate = new KeyframeGate();
        assertFalse(gate.accept(false, 0, 4)); // Joined in the middle
        assertTrue(gate.accept(true, 0, 5));
        assertTrue(gate.accept(false, 0, 6));
        assertFalse(gate.accept(false, 0, 8)); // 7 is missing
        assertTrue(gate.isWaiting());
        assertFalse(gate.accept(false, 0, 9));
        assertTrue(gate.accept(true, 0, 10));
        assertFalse(gate.isWaiting());
    }

    @Test
    void framesOfTheUpperLayerAreNotMissed() {
        KeyframeGate gate = new KeyframeGate();
        assertTrue(gate.accept(true, 0, 1));
        // The upper frame after 1 was dropped
        assertTrue(gate.accept(false, 0, 2));
        assertTrue(gate.accept(false, 1, 2));
        // An upper frame after a base frame that is missing
        assertFalse(gate.accept(false, 1, 3));
    }

    @Test
    void dropsTheAskedShareButNeverKeyframes() {
        FrameDropper any = new FrameDropper(FrameDropper.Policy.ANY_DELTA, 0.2, new Random(1));
        FrameDropper upper = new FrameDropper(FrameDropper.Policy.UPPER_LAYER, 0.2, new Random(1));
        FrameDropper none = new FrameDropper(FrameDropper.Policy.NONE, 0.2, new Random(1));
        for (int i = 0; i < 6000; i++) {
            boolean keyframe = i % 60 == 0;
            assertFalse(any.drops(keyframe, i % 2) && keyframe);
            assertFalse(upper.drops(keyframe, i % 2) && i % 2 == 0);
            assertFalse(none.drops(keyframe, i % 2));
        }
        assertEquals(0.2, any.droppedShare(), 0.02);
        assertEquals(0.2, upper.droppedShare(), 0.01);
    }

    @Test
    void answersTheWebSocketHandshakeOfTheStandard() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WebSocketFrames.acceptKey("dGhlIHNhbXBsZSBub25jZQ=="));
    }

    @Test
    void writesHeadersForEverySize() {
        assertArrayEquals(new byte[] {(byte) 0x82, 125}, bytes(WebSocketFrames.header(WebSocketFrames.BINARY, 125)));
        assertArrayEquals(new byte[] {(byte) 0x81, 126, 1, 0}, bytes(WebSocketFrames.header(WebSocketFrames.TEXT, 256)));
        assertArrayEquals(new byte[] {(byte) 0x82, 127, 0, 0, 0, 0, 0, 1, 0, 0}, bytes(WebSocketFrames.header(WebSocketFrames.BINARY, 65536)));
    }

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    /** As a browser sends it. */
    private static byte[] masked(int first, byte[] data) {
        ByteBuffer frame = ByteBuffer.allocate(14 + data.length).put((byte) first);
        if (data.length < 126) {
            frame.put((byte) (0x80 | data.length));
        } else {
            frame.put((byte) (0x80 | 127)).putLong(data.length);
        }
        byte[] mask = {0x37, (byte) 0xFA, 0x21, (byte) 0x9D};
        frame.put(mask);
        for (int i = 0; i < data.length; i++) {
            frame.put((byte) (data[i] ^ mask[i % 4]));
        }
        return bytes(frame.flip());
    }

    @Test
    void readsMaskedMessagesOfAnyLengthAndInParts() throws IOException {
        for (int length : new int[] {0, 1, 7, 8, 13, 125, 70_001}) {
            byte[] data = new byte[length];
            new Random(length).nextBytes(data);
            WebSocketFrames.Message message = WebSocketFrames.read(input(masked(0x82, data)));
            assertEquals(WebSocketFrames.BINARY, message.opcode());
            assertArrayEquals(data, message.data());
        }
        ByteArrayOutputStream parts = new ByteArrayOutputStream();
        parts.write(masked(0x01, "Hel".getBytes()));
        parts.write(masked(0x89, "ping".getBytes()));
        parts.write(masked(0x80, "lo".getBytes()));
        assertEquals("Hello", WebSocketFrames.read(input(parts.toByteArray())).text());
    }

    @Test
    void rejectsUnmaskedAndOversizedMessages() {
        assertThrows(IOException.class, () -> WebSocketFrames.read(input(new byte[] {(byte) 0x82, 1, 0, 0, 0, 0, 0})));
        byte[] huge = ByteBuffer.allocate(20).put((byte) 0x82).put((byte) 0xFF).putLong(1L << 40).array();
        assertThrows(IOException.class, () -> WebSocketFrames.read(input(huge)));
    }

    @Test
    void theFastestMessageRelatesTheClocks() {
        ClockOffset clock = new ClockOffset();
        assertFalse(clock.isKnown());
        clock.observe(100, 5130);
        clock.observe(200, 5203);
        clock.observe(300, 5340);
        assertEquals(5403, clock.toLocalMs(400), 1e-9);
    }

    @Test
    void percentilesAndProcessKinds() {
        Samples samples = new Samples();
        assertTrue(Double.isNaN(samples.percentile(0.5)));
        for (int i = 2000; i >= 0; i--) {
            samples.add(i);
        }
        assertEquals(1000, samples.percentile(0.5));
        assertEquals(1900, samples.percentile(0.95));
        assertEquals("gpu-process", ProcessUsage.role("C:\\x\\jcef_helper.exe --type=gpu-process --no-sandbox"));
        assertEquals("java", ProcessUsage.role("java -jar bench.jar"));
    }
}

package io.github.mnaputra.craftron.browser.stream;

import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.AudioChunk;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Goodbye;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Hello;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.NeedKeyframe;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Ping;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Pong;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.StreamStats;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StreamFrameCodecTest {

    @Test
    void roundTripsEveryFrameType() throws IOException {
        List<Frame> frames = List.of(
                new Hello(StreamFrameCodec.ROLE_HOST_INGEST, "minecraft:overworld@10,64,-5", 3, "tok-abc", 1280, 720, 30),
                new DecoderConfig("{\"codec\":\"vp8\",\"codedWidth\":1280,\"codedHeight\":720}"),
                new VideoChunk(42, 21, 123_456_789L, true, 0, 1280, 720, new byte[]{1, 2, 3, 4}),
                new VideoChunk(43, 21, 123_490_122L, false, 1, 1280, 720, new byte[]{5, 6}),
                new AudioChunk(7, 123_460_000L, 48000, 2, new byte[]{9, 8, 7}),
                new NeedKeyframe(3),
                new StreamStats(1450, 30, 12, true),
                new Ping(999_999L),
                new Pong(999_999L),
                new Goodbye("Host left")
        );

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        for (Frame f : frames) {
            StreamFrameCodec.write(out, f);
        }

        DataInputStream in = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()));
        for (Frame expected : frames) {
            Frame actual = StreamFrameCodec.read(in);
            if (expected instanceof VideoChunk ev && actual instanceof VideoChunk av) {
                assertEquals(ev.sequence(), av.sequence());
                assertEquals(ev.baseIndex(), av.baseIndex());
                assertEquals(ev.ptsUs(), av.ptsUs());
                assertEquals(ev.keyframe(), av.keyframe());
                assertEquals(ev.temporalLayer(), av.temporalLayer());
                assertEquals(ev.width(), av.width());
                assertEquals(ev.height(), av.height());
                assertArrayEquals(ev.data(), av.data());
            } else if (expected instanceof AudioChunk ea && actual instanceof AudioChunk aa) {
                assertEquals(ea.sequence(), aa.sequence());
                assertEquals(ea.ptsUs(), aa.ptsUs());
                assertEquals(ea.sampleRate(), aa.sampleRate());
                assertEquals(ea.channels(), aa.channels());
                assertArrayEquals(ea.data(), aa.data());
            } else {
                assertEquals(expected, actual);
            }
        }
    }

    @Test
    void rejectsOutOfBoundsFrameLengthAndUnknownType() throws IOException {
        ByteArrayOutputStream oversized = new ByteArrayOutputStream();
        new DataOutputStream(oversized).writeInt(StreamFrameCodec.MAX_FRAME_BYTES + 100);
        assertThrows(IOException.class, () -> StreamFrameCodec.read(new DataInputStream(new ByteArrayInputStream(oversized.toByteArray()))));

        ByteArrayOutputStream unknown = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(unknown);
        out.writeInt(2);
        out.writeByte(99);
        out.writeByte(0);
        assertThrows(IOException.class, () -> StreamFrameCodec.read(new DataInputStream(new ByteArrayInputStream(unknown.toByteArray()))));
    }
}

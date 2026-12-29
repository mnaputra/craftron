package io.github.mnaputra.craftron.browser.stream;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Binary framed TCP wire protocol shared by Mode B hosts, the server relay, and viewers.
 * <p>
 * Wire layout: {@code int payloadLength} followed by {@code byte type} and type-specific fields.
 * Maximum frame size is strictly bounded so corrupt or hostile sockets are rejected immediately.
 */
public final class StreamFrameCodec {
    public static final int MAX_FRAME_BYTES = 2 * 1024 * 1024;
    public static final int MAX_STRING_BYTES = 4096;

    public static final byte ROLE_HOST_INGEST = 0;
    public static final byte ROLE_VIEWER_SUB = 1;

    public static final byte FLAG_KEYFRAME = 1;
    public static final byte STAT_CORS_AUDIO_BLOCKED = 1;

    public enum FrameType {
        HELLO(1),
        DECODER_CONFIG(2),
        VIDEO_CHUNK(3),
        AUDIO_CHUNK(4),
        NEED_KEYFRAME(5),
        STREAM_STATS(6),
        PING(7),
        PONG(8),
        GOODBYE(9);

        public final byte code;

        FrameType(int code) {
            this.code = (byte) code;
        }

        public static FrameType of(byte code) throws IOException {
            for (FrameType type : values()) {
                if (type.code == code) {
                    return type;
                }
            }
            throw new IOException("Unknown stream frame type: " + code);
        }
    }

    public sealed interface Frame permits Hello, DecoderConfig, VideoChunk, AudioChunk, NeedKeyframe, StreamStats, Ping, Pong, Goodbye {
        FrameType type();
    }

    public record Hello(
            byte role,
            String screenKey,
            int hostEpoch,
            String authToken,
            int width,
            int height,
            int fps
    ) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.HELLO;
        }
    }

    public record DecoderConfig(String configJson) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.DECODER_CONFIG;
        }
    }

    public record VideoChunk(
            int sequence,
            int baseIndex,
            long ptsUs,
            boolean keyframe,
            int temporalLayer,
            int width,
            int height,
            byte[] data
    ) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.VIDEO_CHUNK;
        }
    }

    public record AudioChunk(
            int sequence,
            long ptsUs,
            int sampleRate,
            int channels,
            byte[] data
    ) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.AUDIO_CHUNK;
        }
    }

    public record NeedKeyframe(int hostEpoch) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.NEED_KEYFRAME;
        }
    }

    public record StreamStats(
            int bitrateKbps,
            int fps,
            int encodeMs,
            boolean corsAudioBlocked
    ) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.STREAM_STATS;
        }
    }

    public record Ping(long sentNanos) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.PING;
        }
    }

    public record Pong(long sentNanos) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.PONG;
        }
    }

    public record Goodbye(String reason) implements Frame {
        @Override
        public FrameType type() {
            return FrameType.GOODBYE;
        }
    }

    private StreamFrameCodec() {}

    public static void write(DataOutputStream out, Frame frame) throws IOException {
        switch (frame) {
            case Hello h -> {
                byte[] screenBytes = utf8(h.screenKey(), MAX_STRING_BYTES);
                byte[] tokenBytes = utf8(h.authToken(), MAX_STRING_BYTES);
                int bodyLen = 1 + 1 + 2 + screenBytes.length + 4 + 2 + tokenBytes.length + 4 + 4 + 4;
                checkLength(bodyLen);
                out.writeInt(bodyLen);
                out.writeByte(FrameType.HELLO.code);
                out.writeByte(h.role());
                out.writeShort(screenBytes.length);
                out.write(screenBytes);
                out.writeInt(h.hostEpoch());
                out.writeShort(tokenBytes.length);
                out.write(tokenBytes);
                out.writeInt(h.width());
                out.writeInt(h.height());
                out.writeInt(h.fps());
            }
            case DecoderConfig c -> {
                byte[] jsonBytes = utf8(c.configJson(), MAX_STRING_BYTES);
                int bodyLen = 1 + 4 + jsonBytes.length;
                checkLength(bodyLen);
                out.writeInt(bodyLen);
                out.writeByte(FrameType.DECODER_CONFIG.code);
                out.writeInt(jsonBytes.length);
                out.write(jsonBytes);
            }
            case VideoChunk v -> {
                int bodyLen = 1 + 4 + 4 + 8 + 1 + 1 + 2 + 2 + 4 + v.data().length;
                checkLength(bodyLen);
                out.writeInt(bodyLen);
                out.writeByte(FrameType.VIDEO_CHUNK.code);
                out.writeInt(v.sequence());
                out.writeInt(v.baseIndex());
                out.writeLong(v.ptsUs());
                out.writeByte(v.keyframe() ? FLAG_KEYFRAME : 0);
                out.writeByte(v.temporalLayer());
                out.writeShort(v.width());
                out.writeShort(v.height());
                out.writeInt(v.data().length);
                out.write(v.data());
            }
            case AudioChunk a -> {
                int bodyLen = 1 + 4 + 8 + 4 + 1 + 4 + a.data().length;
                checkLength(bodyLen);
                out.writeInt(bodyLen);
                out.writeByte(FrameType.AUDIO_CHUNK.code);
                out.writeInt(a.sequence());
                out.writeLong(a.ptsUs());
                out.writeInt(a.sampleRate());
                out.writeByte(a.channels());
                out.writeInt(a.data().length);
                out.write(a.data());
            }
            case NeedKeyframe k -> {
                out.writeInt(5);
                out.writeByte(FrameType.NEED_KEYFRAME.code);
                out.writeInt(k.hostEpoch());
            }
            case StreamStats s -> {
                out.writeInt(1 + 4 + 4 + 4 + 1);
                out.writeByte(FrameType.STREAM_STATS.code);
                out.writeInt(s.bitrateKbps());
                out.writeInt(s.fps());
                out.writeInt(s.encodeMs());
                out.writeByte(s.corsAudioBlocked() ? STAT_CORS_AUDIO_BLOCKED : 0);
            }
            case Ping p -> {
                out.writeInt(9);
                out.writeByte(FrameType.PING.code);
                out.writeLong(p.sentNanos());
            }
            case Pong p -> {
                out.writeInt(9);
                out.writeByte(FrameType.PONG.code);
                out.writeLong(p.sentNanos());
            }
            case Goodbye g -> {
                byte[] reasonBytes = utf8(g.reason(), MAX_STRING_BYTES);
                int bodyLen = 1 + 2 + reasonBytes.length;
                checkLength(bodyLen);
                out.writeInt(bodyLen);
                out.writeByte(FrameType.GOODBYE.code);
                out.writeShort(reasonBytes.length);
                out.write(reasonBytes);
            }
        }
        out.flush();
    }

    public static Frame read(DataInputStream in) throws IOException {
        int bodyLen;
        try {
            bodyLen = in.readInt();
        } catch (EOFException e) {
            throw e;
        }
        checkLength(bodyLen);
        FrameType type = FrameType.of(in.readByte());
        return switch (type) {
            case HELLO -> {
                byte role = in.readByte();
                String screenKey = readShortString(in);
                int hostEpoch = in.readInt();
                String authToken = readShortString(in);
                int width = in.readInt();
                int height = in.readInt();
                int fps = in.readInt();
                yield new Hello(role, screenKey, hostEpoch, authToken, width, height, fps);
            }
            case DECODER_CONFIG -> {
                int len = in.readInt();
                if (len < 0 || len > MAX_STRING_BYTES) {
                    throw new IOException("Invalid decoder config length: " + len);
                }
                yield new DecoderConfig(new String(in.readNBytes(len), StandardCharsets.UTF_8));
            }
            case VIDEO_CHUNK -> {
                int seq = in.readInt();
                int baseIndex = in.readInt();
                long ptsUs = in.readLong();
                boolean keyframe = (in.readByte() & FLAG_KEYFRAME) != 0;
                int layer = in.readUnsignedByte();
                int width = in.readUnsignedShort();
                int height = in.readUnsignedShort();
                int dataLen = in.readInt();
                if (dataLen < 0 || dataLen > MAX_FRAME_BYTES) {
                    throw new IOException("Invalid video chunk length: " + dataLen);
                }
                byte[] data = readExact(in, dataLen);
                yield new VideoChunk(seq, baseIndex, ptsUs, keyframe, layer, width, height, data);
            }
            case AUDIO_CHUNK -> {
                int seq = in.readInt();
                long ptsUs = in.readLong();
                int sampleRate = in.readInt();
                int channels = in.readUnsignedByte();
                int dataLen = in.readInt();
                if (dataLen < 0 || dataLen > MAX_FRAME_BYTES) {
                    throw new IOException("Invalid audio chunk length: " + dataLen);
                }
                byte[] data = readExact(in, dataLen);
                yield new AudioChunk(seq, ptsUs, sampleRate, channels, data);
            }
            case NEED_KEYFRAME -> new NeedKeyframe(in.readInt());
            case STREAM_STATS -> {
                int bitrate = in.readInt();
                int fps = in.readInt();
                int encodeMs = in.readInt();
                boolean corsBlocked = (in.readByte() & STAT_CORS_AUDIO_BLOCKED) != 0;
                yield new StreamStats(bitrate, fps, encodeMs, corsBlocked);
            }
            case PING -> new Ping(in.readLong());
            case PONG -> new Pong(in.readLong());
            case GOODBYE -> new Goodbye(readShortString(in));
        };
    }

    private static byte[] utf8(String text, int maxBytes) throws IOException {
        byte[] bytes = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            throw new IOException("String exceeds maximum length: " + bytes.length);
        }
        return bytes;
    }

    private static String readShortString(DataInputStream in) throws IOException {
        int len = in.readUnsignedShort();
        if (len > MAX_STRING_BYTES) {
            throw new IOException("String exceeds maximum length: " + len);
        }
        return new String(readExact(in, len), StandardCharsets.UTF_8);
    }

    private static byte[] readExact(DataInputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        in.readFully(buf);
        return buf;
    }

    private static void checkLength(int bodyLen) throws IOException {
        if (bodyLen <= 0 || bodyLen > MAX_FRAME_BYTES) {
            throw new IOException("Stream frame length out of bounds: " + bodyLen);
        }
    }
}

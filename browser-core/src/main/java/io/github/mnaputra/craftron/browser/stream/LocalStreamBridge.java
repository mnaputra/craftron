package io.github.mnaputra.craftron.browser.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Per-process token-gated loopback HTTP/WebSocket bridge on {@code http://127.0.0.1:<port>/<token>/}.
 * <p>
 * Chromium disables WebCodecs ({@code VideoEncoder}/{@code VideoDecoder}) on {@code about:blank}, whereas loopback
 * {@code 127.0.0.1} is a secure context. The random path token prevents arbitrary web pages from connecting to
 * Craftron's internal encoder/decoder workers.
 */
public final class LocalStreamBridge implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron-StreamBridge");
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_WS_PAYLOAD = 16 * 1024 * 1024;
    private static final VarHandle LONGS = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

    private static final int OPCODE_CONTINUATION = 0;
    public static final int OPCODE_TEXT = 1;
    public static final int OPCODE_BINARY = 2;
    private static final int OPCODE_CLOSE = 8;
    private static final int OPCODE_PING = 9;
    private static final int OPCODE_PONG = 10;

    public interface WsHandler {
        void onOpen(WsConnection connection);

        void onMessage(int opcode, byte[] data) throws IOException;

        /**
         * Zero-allocation variant invoked on the connection reader thread. Implementations must not retain
         * {@code data} after returning.
         */
        default void onMessage(int opcode, byte[] data, int length) throws IOException {
            onMessage(opcode, length == data.length ? data : Arrays.copyOf(data, length));
        }

        default void onClose() {}
    }

    public static final class WsConnection implements AutoCloseable {
        private static final int WRITE_CHUNK_BYTES = 65_536;
        private final Socket socket;
        private final OutputStream out;
        private byte[] writeScratch = new byte[0];

        WsConnection(Socket socket, OutputStream out) {
            this.socket = socket;
            this.out = out;
        }

        public synchronized void sendText(String text) throws IOException {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            writeFrame(OPCODE_TEXT, bytes, 0, bytes.length);
        }

        public synchronized void sendBinary(ByteBuffer buffer) throws IOException {
            int len = buffer.remaining();
            long startMs = System.currentTimeMillis();
            writeHeader(OPCODE_BINARY, len);
            if (buffer.hasArray()) {
                writeChunked(buffer.array(), buffer.arrayOffset() + buffer.position(), len);
            } else {
                if (writeScratch.length < len) {
                    writeScratch = new byte[len];
                }
                buffer.duplicate().get(writeScratch, 0, len);
                writeChunked(writeScratch, 0, len);
            }
            out.flush();
            long elapsedMs = System.currentTimeMillis() - startMs;
            if (elapsedMs >= 1000L) {
                LOGGER.warn("Slow loopback WebSocket write: {} bytes took {} ms", len, elapsedMs);
            }
        }

        public synchronized void sendBinary(byte[] data) throws IOException {
            writeFrame(OPCODE_BINARY, data, 0, data.length);
        }

        synchronized void sendPong(byte[] data) throws IOException {
            writeFrame(OPCODE_PONG, data, 0, data.length);
        }

        private void writeFrame(int opcode, byte[] data, int offset, int length) throws IOException {
            writeHeader(opcode, length);
            writeChunked(data, offset, length);
            out.flush();
        }

        private void writeChunked(byte[] data, int offset, int length) throws IOException {
            int pos = offset;
            int remaining = length;
            while (remaining > 0) {
                int step = Math.min(remaining, WRITE_CHUNK_BYTES);
                out.write(data, pos, step);
                pos += step;
                remaining -= step;
            }
        }

        private void writeHeader(int opcode, int length) throws IOException {
            out.write(0x80 | (opcode & 0x0F));
            if (length < 126) {
                out.write(length);
            } else if (length < 65536) {
                out.write(126);
                out.write((length >> 8) & 0xFF);
                out.write(length & 0xFF);
            } else {
                out.write(127);
                for (int shift = 56; shift >= 0; shift -= 8) {
                    out.write((int) (((long) length >>> shift) & 0xFF));
                }
            }
        }

        @Override
        public void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }
    }

    private final ServerSocket serverSocket;
    private final String token;
    private final Map<String, Function<String, byte[]>> httpRoutes = new ConcurrentHashMap<>();
    private final Map<String, WsHandler> wsRoutes = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public LocalStreamBridge() throws IOException {
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        this.token = HexFormat.of().formatHex(random);
        this.serverSocket = new ServerSocket(0, 32, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().daemon().name("Craftron-LocalStreamBridge").start(this::acceptLoop);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + serverSocket.getLocalPort() + "/" + token + "/";
    }

    public String url(String route) {
        return baseUrl() + route;
    }

    public void registerHttp(String route, byte[] htmlBytes) {
        httpRoutes.put(route, query -> htmlBytes);
    }

    public void registerWs(String route, WsHandler handler) {
        wsRoutes.put(route, handler);
    }

    public void unregisterWs(String route) {
        wsRoutes.remove(route);
    }

    public static byte[] loadResource(String name) {
        String path = "/craftron-stream/" + name;
        try (InputStream in = LocalStreamBridge.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing stream resource: " + path);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read stream resource: " + path, e);
        }
    }

    private void acceptLoop() {
        while (!closed) {
            try {
                Socket client = serverSocket.accept();
                client.setTcpNoDelay(true);
                try {
                    client.setSendBufferSize(4 * 1024 * 1024);
                    client.setReceiveBufferSize(4 * 1024 * 1024);
                } catch (IOException ignored) {
                    // Best-effort buffer sizing
                }
                Thread.ofPlatform().daemon().name("Craftron-Bridge-Conn").start(() -> handleConnection(client));
            } catch (IOException e) {
                if (!closed) {
                    LOGGER.warn("Local stream bridge accept error", e);
                }
            }
        }
    }

    private void handleConnection(Socket socket) {
        String routeLabel = "?";
        try (socket) {
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 65536);
            BufferedOutputStream out = new BufferedOutputStream(socket.getOutputStream(), 65536);
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                return;
            }
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
                }
            }

            String target = parts[1];
            String path = target;
            String query = "";
            int qIdx = target.indexOf('?');
            if (qIdx >= 0) {
                path = target.substring(0, qIdx);
                query = target.substring(qIdx + 1);
            }
            String expectedPrefix = "/" + token + "/";
            if (!path.startsWith(expectedPrefix)) {
                writeHttp(out, 403, "text/plain", "Forbidden".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String route = path.substring(expectedPrefix.length());
            routeLabel = route;
            String wsKey = headers.get("sec-websocket-key");
            if (wsKey != null && "websocket".equalsIgnoreCase(headers.get("upgrade"))) {
                WsHandler handler = wsRoutes.get(route);
                if (handler == null) {
                    LOGGER.warn("LocalStreamBridge WS route not found: {}", route);
                    writeHttp(out, 404, "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                serveWebSocket(socket, in, out, wsKey, route, handler);
                return;
            }

            Function<String, byte[]> httpHandler = httpRoutes.get(route);
            if (httpHandler == null) {
                writeHttp(out, 404, "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            byte[] body = httpHandler.apply(query);
            LOGGER.info("LocalStreamBridge served {} ({} bytes)", route, body.length);
            writeHttp(out, 200, "text/html; charset=utf-8", body);
        } catch (IOException e) {
            if (!closed) {
                LOGGER.info("LocalStreamBridge connection '{}' ended: {}", routeLabel, e.getMessage());
            }
        }
    }

    private void serveWebSocket(
            Socket socket, BufferedInputStream in, BufferedOutputStream out, String key, String route, WsHandler handler)
            throws IOException {
        String accept = Base64.getEncoder().encodeToString(sha1((key + WS_GUID).getBytes(StandardCharsets.ISO_8859_1)));
        String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        out.write(handshake.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();

        WsConnection connection = new WsConnection(socket, out);
        handler.onOpen(connection);
        DataInputStream dataIn = new DataInputStream(in);
        ReusableBytes scratch = new ReusableBytes();
        try {
            while (!closed && !socket.isClosed()) {
                int opcode = readWebSocketMessageInto(dataIn, connection, scratch);
                if (opcode < 0 || opcode == OPCODE_CLOSE) {
                    LOGGER.info("LocalStreamBridge WS '{}' closed by peer", route);
                    break;
                }
                if (opcode == OPCODE_TEXT || opcode == OPCODE_BINARY) {
                    handler.onMessage(opcode, scratch.data, scratch.length);
                }
            }
        } catch (EOFException ignored) {
            LOGGER.info("LocalStreamBridge WS '{}' reached EOF", route);
        } finally {
            handler.onClose();
        }
    }

    record WsMessage(int opcode, byte[] data) {}

    static final class ReusableBytes {
        byte[] data = new byte[0];
        int length;

        void reset() {
            length = 0;
        }

        void ensureCapacity(int minCapacity) {
            if (data.length < minCapacity) {
                int next = Math.max(minCapacity, Math.max(262_144, data.length + (data.length >> 1)));
                data = Arrays.copyOf(data, Math.min(next, MAX_WS_PAYLOAD));
            }
        }
    }

    /**
     * Reads one complete RFC 6455 WebSocket message, reassembling fragmented continuation frames
     * (Chromium splits large binary messages such as 720p I420 frames into ~128 KiB fragments).
     */
    static WsMessage readWebSocketMessage(DataInputStream dataIn, WsConnection connection) throws IOException {
        ReusableBytes scratch = new ReusableBytes();
        int opcode = readWebSocketMessageInto(dataIn, connection, scratch);
        if (opcode < 0) {
            return null;
        }
        return new WsMessage(opcode, Arrays.copyOf(scratch.data, scratch.length));
    }

    static int readWebSocketMessageInto(DataInputStream dataIn, WsConnection connection, ReusableBytes out) throws IOException {
        int messageOpcode = 0;
        out.reset();

        while (true) {
            int b0 = dataIn.read();
            if (b0 < 0) {
                return -1;
            }
            int b1 = dataIn.readUnsignedByte();
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) {
                len = dataIn.readUnsignedShort();
            } else if (len == 127) {
                len = dataIn.readLong();
            }
            if (len < 0 || len > MAX_WS_PAYLOAD) {
                throw new IOException("WebSocket payload too large: " + len);
            }
            int frameLen = (int) len;
            int maskInt = masked ? dataIn.readInt() : 0;

            if (opcode == OPCODE_CLOSE || opcode == OPCODE_PING || opcode == OPCODE_PONG) {
                byte[] ctrl = new byte[frameLen];
                dataIn.readFully(ctrl);
                if (masked) {
                    unmask(ctrl, 0, frameLen, maskInt);
                }
                if (opcode == OPCODE_CLOSE) {
                    out.data = ctrl;
                    out.length = frameLen;
                    return OPCODE_CLOSE;
                }
                if (opcode == OPCODE_PING && connection != null) {
                    connection.sendPong(ctrl);
                }
                continue;
            }

            if (opcode != OPCODE_CONTINUATION) {
                messageOpcode = opcode;
                out.reset();
            }
            int offset = out.length;
            if (offset + frameLen > MAX_WS_PAYLOAD) {
                throw new IOException("WebSocket payload too large: " + ((long) offset + frameLen));
            }
            out.ensureCapacity(offset + frameLen);
            dataIn.readFully(out.data, offset, frameLen);
            if (masked) {
                unmask(out.data, offset, frameLen, maskInt);
            }
            out.length = offset + frameLen;
            if (fin) {
                return messageOpcode;
            }
        }
    }

    private static void unmask(byte[] data, int offset, int length, int mask) {
        long wide = ((long) mask << 32) | (mask & 0xFFFFFFFFL);
        int i = 0;
        for (; i + 8 <= length; i += 8) {
            LONGS.set(data, offset + i, (long) LONGS.get(data, offset + i) ^ wide);
        }
        for (; i < length; i++) {
            data[offset + i] ^= (byte) (mask >> (24 - 8 * (i & 3)));
        }
    }

    private static void writeHttp(OutputStream out, int code, String contentType, byte[] body) throws IOException {
        String reason = switch (code) {
            case 200 -> "OK";
            case 403 -> "Forbidden";
            default -> "Not Found";
        };
        String header = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder(128);
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                sb.append((char) b);
            }
            if (sb.length() > 8192) {
                throw new IOException("HTTP header line too long");
            }
        }
        return b < 0 && sb.isEmpty() ? null : sb.toString();
    }

    private static byte[] sha1(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // Best effort
        }
    }
}

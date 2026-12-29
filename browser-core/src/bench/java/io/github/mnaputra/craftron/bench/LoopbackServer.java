package io.github.mnaputra.craftron.bench;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small HTTP and WebSocket server for the pages of the benchmark. It listens on this computer only, and every address
 * contains a random token, because other web pages can reach local ports too.
 */
final class LoopbackServer implements Closeable {
    record Request(String method, String path, Map<String, String> headers, byte[] body) {}

    record Response(int status, String contentType, byte[] body, Map<String, String> headers) {
        static Response ok(String contentType, byte[] body) {
            return new Response(200, contentType, body, Map.of());
        }

        static Response text(String contentType, String body) {
            return ok(contentType + "; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
        }

        static Response status(int status) {
            return new Response(status, "text/plain", new byte[0], Map.of());
        }
    }

    interface Route {
        Response handle(Request request) throws IOException;
    }

    interface SocketHandler {
        void onOpen(Connection connection) throws IOException;

        void onMessage(WebSocketFrames.Message message) throws IOException;
    }

    /** An open WebSocket, or an HTTP response that never ends. */
    static final class Connection {
        private final SocketChannel channel;

        private Connection(SocketChannel channel) {
            this.channel = channel;
        }

        synchronized void sendBinary(ByteBuffer payload) throws IOException {
            writeFully(WebSocketFrames.header(WebSocketFrames.BINARY, payload.remaining()), payload);
        }

        synchronized void sendText(String text) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            writeFully(WebSocketFrames.header(WebSocketFrames.TEXT, data.length), ByteBuffer.wrap(data));
        }

        synchronized void sendRaw(ByteBuffer data) throws IOException {
            writeFully(data);
        }

        private void writeFully(ByteBuffer... buffers) throws IOException {
            ByteBuffer last = buffers[buffers.length - 1];
            while (last.hasRemaining()) {
                channel.write(buffers);
            }
        }

        void close() {
            try {
                channel.close();
            } catch (IOException ignored) {
                // The page is gone already
            }
        }
    }

    private final ServerSocketChannel server;
    private final String token;
    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    private final Map<String, SocketHandler> sockets = new ConcurrentHashMap<>();
    private final Map<String, SocketHandler> streams = new ConcurrentHashMap<>();
    private final Map<Connection, Boolean> open = new ConcurrentHashMap<>();

    LoopbackServer() throws IOException {
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        this.token = HexFormat.of().formatHex(random);
        this.server = ServerSocketChannel.open().bind(new InetSocketAddress("127.0.0.1", 0));
        Thread.ofPlatform().daemon().name("Bench-Loopback").start(this::acceptAll);
    }

    int port() {
        return server.socket().getLocalPort();
    }

    /** @param host {@code 127.0.0.1} or {@code localhost}, which are different sites to Chromium */
    String url(String host, String path) {
        return "http://" + host + ":" + port() + "/" + token + "/" + path;
    }

    void route(String path, Route route) {
        routes.put(path, route);
    }

    void socket(String path, SocketHandler handler) {
        sockets.put(path, handler);
    }

    /** A GET request answered with bytes until the connection closes. */
    void stream(String path, SocketHandler handler) {
        streams.put(path, handler);
    }

    static byte[] resource(String name) {
        try (InputStream in = LoopbackServer.class.getResourceAsStream("/craftron-bench/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing resource " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void acceptAll() {
        while (server.isOpen()) {
            try {
                SocketChannel channel = server.accept();
                Thread.ofPlatform().daemon().name("Bench-Connection").start(() -> serve(channel));
            } catch (IOException e) {
                return; // Closed
            }
        }
    }

    private void serve(SocketChannel channel) {
        Connection connection = new Connection(channel);
        open.put(connection, true);
        try {
            channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
            channel.setOption(StandardSocketOptions.SO_SNDBUF, 4 * 1024 * 1024);
            DataInputStream in = new DataInputStream(new BufferedInputStream(Channels.newInputStream(channel), 1 << 16));
            while (serveOne(in, connection)) {
                // The browser keeps using the connection
            }
        } catch (IOException ignored) {
            // The page closed the connection
        } finally {
            open.remove(connection);
            connection.close();
        }
    }

    private boolean serveOne(DataInputStream in, Connection connection) throws IOException {
        String line = readLine(in);
        String[] parts = line.split(" ");
        if (parts.length != 3) {
            return false;
        }
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String header = readLine(in); !header.isEmpty(); header = readLine(in)) {
            int colon = header.indexOf(':');
            if (colon > 0) {
                headers.put(header.substring(0, colon).trim(), header.substring(colon + 1).trim());
            }
        }
        byte[] body = new byte[Integer.parseInt(headers.getOrDefault("Content-Length", "0"))];
        in.readFully(body);
        String prefix = "/" + token + "/";
        String target = parts[1].split("\\?", 2)[0];
        String path = target.startsWith(prefix) ? target.substring(prefix.length()) : "";

        SocketHandler socket = sockets.get(path);
        if (socket != null && headers.containsKey("Sec-WebSocket-Key")) {
            connection.sendRaw(ascii("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + WebSocketFrames.acceptKey(headers.get("Sec-WebSocket-Key")) + "\r\n\r\n"));
            socket.onOpen(connection);
            for (WebSocketFrames.Message message = WebSocketFrames.read(in); message.opcode() != WebSocketFrames.CLOSE;
                    message = WebSocketFrames.read(in)) {
                socket.onMessage(message);
            }
            return false;
        }
        SocketHandler stream = streams.get(path);
        if (stream != null) {
            connection.sendRaw(ascii("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                    + "Cache-Control: no-store\r\nConnection: close\r\n\r\n"));
            stream.onOpen(connection);
            in.read(); // Until the page goes away
            return false;
        }
        Route route = routes.get(path);
        Response response = route == null
                ? Response.status(404)
                : route.handle(new Request(parts[0], parts[1], headers, body));
        StringBuilder head = new StringBuilder("HTTP/1.1 ").append(response.status()).append(" -\r\nContent-Type: ")
                .append(response.contentType()).append("\r\nContent-Length: ").append(response.body().length)
                .append("\r\nCache-Control: no-store\r\n");
        response.headers().forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
        connection.sendRaw(ascii(head.append("\r\n").toString()));
        connection.sendRaw(ByteBuffer.wrap(response.body()));
        return true;
    }

    /** Serves a media file, also in parts, because {@code <video>} needs them to jump back to the start. */
    static Response media(Request request, byte[] file, Map<String, String> headers) {
        Map<String, String> all = new TreeMap<>(headers);
        all.put("Accept-Ranges", "bytes");
        String range = request.headers().get("Range");
        if (range == null || !range.matches("bytes=\\d+-\\d*")) {
            return new Response(200, "video/webm", file, all);
        }
        String[] bounds = range.substring(6).split("-", 2);
        int from = Integer.parseInt(bounds[0]);
        int to = bounds[1].isEmpty() ? file.length - 1 : Math.min(file.length - 1, Integer.parseInt(bounds[1]));
        if (from > to) {
            return Response.status(416);
        }
        all.put("Content-Range", String.format(Locale.ROOT, "bytes %d-%d/%d", from, to, file.length));
        return new Response(206, "video/webm", java.util.Arrays.copyOfRange(file, from, to + 1), all);
    }

    private static ByteBuffer ascii(String text) {
        return ByteBuffer.wrap(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0 || line.length() > 16384) {
                throw new IOException("Connection closed");
            }
            if (c != '\r') {
                line.append((char) c);
            }
        }
        return line.toString();
    }

    @Override
    public void close() throws IOException {
        server.close();
        open.keySet().forEach(Connection::close);
    }
}

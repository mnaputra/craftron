package io.github.mnaputra.craftron.browser.media;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight HTTP/1.1 Range media server built on JDK's {@link HttpServer} and virtual threads.
 * <p>
 * Serves {@code /health}, {@code /media/manifest.json}, and {@code GET/HEAD /media/{id}} with RFC 9110
 * {@code 206 Partial Content}, {@code ETag}/{@code 304 Not Modified}, and CORS headers so Chromium playback
 * and spatial WebAudio work seamlessly off Minecraft's Netty channel.
 * Optional {@code PUT/DELETE /media/{id}} require a configured non-empty Bearer {@code adminToken}.
 */
public final class MediaHttpServer implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("CraftronMediaHttp");
    private static final int STREAM_CHUNK_BYTES = 64 * 1024;
    private static final String MEDIA_PREFIX = "/media/";
    private static final String PLAYER_PREFIX = "/player/";
    private static final String SIGNAGE_VIDEO_PLAYER_FILE = "signage-video.html";
    private static final String SIGNAGE_VIDEO_PLAYER_RESOURCE = "/craftron/player/signage-video.html";
    private static final byte[] SIGNAGE_VIDEO_PLAYER_HTML = loadResource(SIGNAGE_VIDEO_PLAYER_RESOURCE);
    private static final String CINEMA_PLAYER_FILE = "cinema.html";
    private static final String CINEMA_PLAYER_RESOURCE = "/craftron/player/cinema.html";
    private static final byte[] CINEMA_PLAYER_HTML = loadResource(CINEMA_PLAYER_RESOURCE);

    private final ServerMediaStore store;
    private final int configuredPort;
    private final byte[] adminTokenBytes;
    private volatile HttpServer server;
    private volatile ExecutorService executor;
    private volatile boolean running;

    public MediaHttpServer(ServerMediaStore store, int port, String adminToken) {
        this.store = store;
        this.configuredPort = port;
        String trimmed = adminToken == null ? "" : adminToken.trim();
        this.adminTokenBytes = trimmed.isEmpty() ? null : trimmed.getBytes(StandardCharsets.UTF_8);
    }

    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        HttpServer http = HttpServer.create(new InetSocketAddress(configuredPort), 0);
        ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor();
        http.setExecutor(vtExecutor);
        http.createContext("/health", this::handleHealth);
        http.createContext("/media/", this::handleMedia);
        http.createContext("/player/", this::handlePlayer);
        http.start();
        this.server = http;
        this.executor = vtExecutor;
        this.running = true;
        LOGGER.info("Craftron MediaHttpServer listening on port {} ({} assets indexed)",
                http.getAddress().getPort(), store.assetCount());
    }

    public int boundPort() {
        HttpServer http = this.server;
        return http != null ? http.getAddress().getPort() : configuredPort;
    }

    public static String signageVideoPlayerUrl(String baseUrl, String mediaId) {
        String base = trimTrailingSlashes(baseUrl);
        return base + PLAYER_PREFIX + SIGNAGE_VIDEO_PLAYER_FILE + "?id=" + mediaId;
    }

    public static String cinemaPlayerUrl(String baseUrl, String roomId, String sourceUrl, double driftSeekThresholdSec) {
        String base = trimTrailingSlashes(baseUrl);
        String room = (roomId == null || roomId.isBlank()) ? SignageUri.DEFAULT_CINEMA_ROOM : roomId.trim().toLowerCase(java.util.Locale.ROOT);
        double clampedDrift = Math.clamp(driftSeekThresholdSec, 0.5, 10.0);
        String url = base + PLAYER_PREFIX + CINEMA_PLAYER_FILE
                + "?room=" + java.net.URLEncoder.encode(room, StandardCharsets.UTF_8)
                + "&driftSeek=" + String.format(java.util.Locale.ROOT, "%.2f", clampedDrift);
        if (sourceUrl != null && !sourceUrl.isBlank()) {
            url += "&src=" + java.net.URLEncoder.encode(sourceUrl.trim(), StandardCharsets.UTF_8);
        }
        return url;
    }

    private static String trimTrailingSlashes(String value) {
        String base = value == null ? "" : value.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void close() {
        running = false;
        HttpServer http = this.server;
        this.server = null;
        if (http != null) {
            http.stop(0);
        }
        ExecutorService exec = this.executor;
        this.executor = null;
        if (exec != null) {
            exec.close();
        }
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            if ("OPTIONS".equalsIgnoreCase(method)) {
                sendCorsPreflight(exchange, "GET, HEAD, OPTIONS");
                return;
            }
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            JsonObject json = new JsonObject();
            json.addProperty("status", "ok");
            json.addProperty("assets", store.assetCount());
            json.addProperty("totalBytes", store.totalSizeBytes());
            addCorsHeaders(exchange.getResponseHeaders());
            sendJson(exchange, 200, json.toString(), "HEAD".equalsIgnoreCase(method));
        }
    }

    private void handleMedia(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod().toUpperCase(java.util.Locale.ROOT);
            if ("OPTIONS".equals(method)) {
                sendCorsPreflight(exchange, "GET, HEAD, PUT, DELETE, OPTIONS");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if (!path.startsWith(MEDIA_PREFIX)) {
                sendJson(exchange, 404, errorJson("Not found"));
                return;
            }
            String name = path.substring(MEDIA_PREFIX.length());
            if ("clock".equals(name)) {
                if (!"GET".equals(method) && !"HEAD".equals(method)) {
                    sendJson(exchange, 405, errorJson("Method not allowed"));
                    return;
                }
                Headers headers = exchange.getResponseHeaders();
                addCorsHeaders(headers);
                headers.set("Cache-Control", "no-store");
                JsonObject json = new JsonObject();
                json.addProperty("serverTimeMs", System.currentTimeMillis());
                sendJson(exchange, 200, json.toString(), "HEAD".equals(method));
                return;
            }
            if (ServerMediaStore.MANIFEST_FILE.equals(name)) {
                if (!"GET".equals(method) && !"HEAD".equals(method)) {
                    sendJson(exchange, 405, errorJson("Method not allowed"));
                    return;
                }
                Headers headers = exchange.getResponseHeaders();
                addCorsHeaders(headers);
                headers.set("Cache-Control", "no-cache");
                sendJson(exchange, 200, store.manifestJson(), "HEAD".equals(method));
                return;
            }
            if (!ServerMediaStore.isValidId(name)) {
                sendJson(exchange, 400, errorJson("Invalid media ID"));
                return;
            }
            switch (method) {
                case "GET", "HEAD" -> handleReadAsset(exchange, name, "HEAD".equals(method));
                case "PUT" -> handlePutAsset(exchange, name);
                case "DELETE" -> handleDeleteAsset(exchange, name);
                default -> sendJson(exchange, 405, errorJson("Method not allowed"));
            }
        } catch (ServerMediaStore.MediaStoreException e) {
            sendJson(exchange, e.statusCode(), errorJson(e.getMessage()));
        } catch (IOException e) {
            LOGGER.debug("MediaHttpServer I/O error on {}: {}", exchange.getRequestURI(), e.getMessage());
        }
    }

    private void handlePlayer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod().toUpperCase(java.util.Locale.ROOT);
            if ("OPTIONS".equals(method)) {
                sendCorsPreflight(exchange, "GET, HEAD, OPTIONS");
                return;
            }
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String name = path.startsWith(PLAYER_PREFIX) ? path.substring(PLAYER_PREFIX.length()) : "";
            byte[] html = switch (name) {
                case SIGNAGE_VIDEO_PLAYER_FILE -> SIGNAGE_VIDEO_PLAYER_HTML;
                case CINEMA_PLAYER_FILE -> CINEMA_PLAYER_HTML;
                default -> null;
            };
            if (html == null) {
                sendJson(exchange, 404, errorJson("Player page not found"));
                return;
            }
            Headers headers = exchange.getResponseHeaders();
            addCorsHeaders(headers);
            headers.set("Content-Type", "text/html; charset=utf-8");
            headers.set("Cache-Control", "public, max-age=300");
            if ("HEAD".equals(method)) {
                headers.set("Content-Length", Integer.toString(html.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, html.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(html);
            }
        } catch (IOException e) {
            LOGGER.debug("MediaHttpServer I/O error on {}: {}", exchange.getRequestURI(), e.getMessage());
        }
    }

    private static byte[] loadResource(String resourcePath) {
        try (InputStream in = MediaHttpServer.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Missing embedded resource: " + resourcePath);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load embedded resource: " + resourcePath, e);
        }
    }

    private void handleReadAsset(HttpExchange exchange, String id, boolean headOnly) throws IOException {
        Optional<MediaAsset> assetOpt = store.get(id);
        Optional<Path> fileOpt = store.resolveFile(id);
        if (assetOpt.isEmpty() || fileOpt.isEmpty()) {
            sendJson(exchange, 404, errorJson("Media asset not found"));
            return;
        }
        MediaAsset asset = assetOpt.get();
        Path file = fileOpt.get();
        long fileSize = Files.size(file);
        String etag = "\"" + asset.sha256() + "\"";

        Headers res = exchange.getResponseHeaders();
        addCorsHeaders(res);
        res.set("Content-Type", asset.mimeType());
        res.set("Accept-Ranges", "bytes");
        res.set("ETag", etag);
        res.set("Cache-Control", "public, max-age=86400");

        String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
        if (etagMatches(ifNoneMatch, etag)) {
            exchange.sendResponseHeaders(304, -1);
            return;
        }

        String rangeHeader = exchange.getRequestHeaders().getFirst("Range");
        ByteRange.ParseResult parsed = ByteRange.parse(rangeHeader, fileSize);
        if (parsed instanceof ByteRange.Unsatisfiable unsat) {
            res.set("Content-Range", "bytes */" + unsat.totalSize());
            exchange.sendResponseHeaders(416, -1);
            return;
        }

        long start = 0L;
        long end = fileSize - 1L;
        int status = 200;
        if (parsed instanceof ByteRange.Valid valid) {
            start = valid.range().start();
            end = valid.range().end();
            status = 206;
            res.set("Content-Range", valid.range().contentRangeHeader(fileSize));
        }

        long contentLength = fileSize == 0 ? 0 : (end - start + 1L);
        if (headOnly) {
            res.set("Content-Length", Long.toString(contentLength));
            exchange.sendResponseHeaders(status, -1);
            return;
        }

        exchange.sendResponseHeaders(status, contentLength == 0 ? -1 : contentLength);
        if (contentLength <= 0) {
            return;
        }
        streamSlice(file, start, contentLength, exchange.getResponseBody());
    }

    private void handlePutAsset(HttpExchange exchange, String id) throws IOException {
        if (!checkAdminAuth(exchange)) {
            return;
        }
        long declaredLength = parseContentLength(exchange.getRequestHeaders().getFirst("Content-Length"));
        try (InputStream body = exchange.getRequestBody()) {
            MediaAsset saved = store.put(id, body, declaredLength, "http-admin");
            JsonObject json = new JsonObject();
            json.addProperty("id", saved.id());
            json.addProperty("sha256", saved.sha256());
            json.addProperty("mimeType", saved.mimeType());
            json.addProperty("extension", saved.extension());
            json.addProperty("sizeBytes", saved.sizeBytes());
            addCorsHeaders(exchange.getResponseHeaders());
            sendJson(exchange, 201, json.toString(), false);
        }
    }

    private void handleDeleteAsset(HttpExchange exchange, String id) throws IOException {
        if (!checkAdminAuth(exchange)) {
            return;
        }
        boolean deleted = store.delete(id);
        addCorsHeaders(exchange.getResponseHeaders());
        if (!deleted) {
            sendJson(exchange, 404, errorJson("Media asset not found"));
            return;
        }
        exchange.sendResponseHeaders(204, -1);
    }

    private boolean checkAdminAuth(HttpExchange exchange) throws IOException {
        if (adminTokenBytes == null) {
            sendJson(exchange, 403, errorJson("HTTP media uploads are disabled (mediaAdminToken not set)"));
            return false;
        }
        String auth = exchange.getRequestHeaders().getFirst("Authorization");
        if (auth == null || !auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
            sendJson(exchange, 401, errorJson("Missing Bearer token"));
            return false;
        }
        byte[] provided = auth.substring(7).trim().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(adminTokenBytes, provided)) {
            exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
            sendJson(exchange, 401, errorJson("Invalid Bearer token"));
            return false;
        }
        return true;
    }

    private static void streamSlice(Path file, long start, long length, OutputStream out) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(STREAM_CHUNK_BYTES);
        long remaining = length;
        long pos = start;
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            while (remaining > 0) {
                buffer.clear();
                int toRead = (int) Math.min(buffer.capacity(), remaining);
                buffer.limit(toRead);
                int read = channel.read(buffer, pos);
                if (read < 0) {
                    break;
                }
                out.write(buffer.array(), 0, read);
                pos += read;
                remaining -= read;
            }
            out.flush();
        }
    }

    private static boolean etagMatches(String header, String target) {
        if (header == null || header.isBlank()) {
            return false;
        }
        String normalizedTarget = normalizeEtag(target);
        for (String candidate : header.split(",")) {
            String trimmed = candidate.trim();
            if ("*".equals(trimmed) || normalizeEtag(trimmed).equalsIgnoreCase(normalizedTarget)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeEtag(String value) {
        String s = value.trim();
        if (s.startsWith("W/") || s.startsWith("w/")) {
            s = s.substring(2).trim();
        }
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static long parseContentLength(String header) {
        if (header == null || header.isBlank()) {
            return -1L;
        }
        try {
            long value = Long.parseLong(header.trim());
            return value >= 0 ? value : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static void addCorsHeaders(Headers headers) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Expose-Headers", "Accept-Ranges, Content-Range, Content-Length, ETag");
    }

    private static void sendCorsPreflight(HttpExchange exchange, String allowMethods) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        addCorsHeaders(headers);
        headers.set("Access-Control-Allow-Methods", allowMethods);
        headers.set("Access-Control-Allow-Headers", "Range, If-None-Match, Authorization, Content-Type");
        exchange.sendResponseHeaders(204, -1);
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        sendJson(exchange, status, json, false);
    }

    private static void sendJson(HttpExchange exchange, int status, String json, boolean headOnly) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        if (headOnly) {
            headers.set("Content-Length", Integer.toString(bytes.length));
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String errorJson(String message) {
        JsonObject obj = new JsonObject();
        obj.addProperty("error", message == null ? "Error" : message);
        return obj.toString();
    }
}

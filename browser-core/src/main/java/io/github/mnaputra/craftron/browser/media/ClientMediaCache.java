package io.github.mnaputra.craftron.browser.media;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Pure-Java client disk cache for server-hosted signage media, keyed by SHA-256 with LRU eviction.
 * <p>
 * Concurrent requests for the same hash coalesce onto a single HTTP download on a virtual thread.
 * Downloads stream directly to a temporary file while verifying both {@code maxFileBytes} and SHA-256
 * before atomically committing to {@code <sha256>.bin}.
 */
public final class ClientMediaCache {
    public static final String INDEX_FILE = "cache-index.json";
    private static final Logger LOGGER = LoggerFactory.getLogger("CraftronMediaCache");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern SHA256_PATTERN = Pattern.compile("[a-f0-9]{64}");
    private static final int COPY_BUFFER_BYTES = 64 * 1024;
    private static final HexFormat HEX = HexFormat.of();

    public record CacheEntry(String sha256, String mimeType, long sizeBytes, long lastAccessMs) {}

    private final Path cacheDir;
    private final Path indexPath;
    private final long maxCacheBytes;
    private final HttpClient httpClient;
    private final Map<String, CacheEntry> entries = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Path>> inFlight = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public ClientMediaCache(Path cacheDir, long maxCacheBytes) {
        this.cacheDir = cacheDir.toAbsolutePath().normalize();
        this.indexPath = this.cacheDir.resolve(INDEX_FILE);
        this.maxCacheBytes = Math.max(1L, maxCacheBytes);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
        loadIndex();
    }

    public Path cacheDir() {
        return cacheDir;
    }

    public long maxCacheBytes() {
        return maxCacheBytes;
    }

    public static boolean isValidSha256(String sha256) {
        return sha256 != null && SHA256_PATTERN.matcher(sha256.toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Returns the cached local file for {@code sha256} and bumps its LRU timestamp if present and intact.
     */
    public Optional<Path> getCached(String sha256) {
        String normalized = normalizeSha256(sha256);
        if (normalized == null) {
            return Optional.empty();
        }
        synchronized (lock) {
            CacheEntry entry = entries.get(normalized);
            if (entry == null) {
                return Optional.empty();
            }
            Path file = safeBlobPath(normalized);
            if (file == null || !Files.isRegularFile(file)) {
                entries.remove(normalized);
                saveIndexQuietly();
                return Optional.empty();
            }
            try {
                if (Files.size(file) != entry.sizeBytes()) {
                    entries.remove(normalized);
                    Files.deleteIfExists(file);
                    saveIndexQuietly();
                    return Optional.empty();
                }
            } catch (IOException e) {
                return Optional.empty();
            }
            long now = System.currentTimeMillis();
            if (now <= entry.lastAccessMs()) {
                now = entry.lastAccessMs() + 1L;
            }
            entries.put(normalized, new CacheEntry(normalized, entry.mimeType(), entry.sizeBytes(), now));
            saveIndexQuietly();
            return Optional.of(file);
        }
    }

    /**
     * Resolves a media file from local cache or downloads it once from {@code mediaUrl} with SHA-256 verification.
     */
    public CompletableFuture<Path> fetchOrGet(URI mediaUrl, String expectedSha256, long maxFileBytes) {
        String sha = normalizeSha256(expectedSha256);
        if (sha == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid SHA-256 hash: " + expectedSha256));
        }
        if (mediaUrl == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("mediaUrl is null"));
        }
        Optional<Path> cached = getCached(sha);
        if (cached.isPresent()) {
            return CompletableFuture.completedFuture(cached.get());
        }
        CompletableFuture<Path> created = new CompletableFuture<>();
        CompletableFuture<Path> existing = inFlight.putIfAbsent(sha, created);
        if (existing != null) {
            return existing;
        }
        long limit = maxFileBytes > 0 ? maxFileBytes : maxCacheBytes;
        Thread.ofVirtual().name("Craftron-MediaDL-" + sha.substring(0, 8)).start(() -> {
            try {
                Path downloaded = downloadAndCommit(mediaUrl, sha, limit);
                created.complete(downloaded);
            } catch (Exception e) {
                created.completeExceptionally(e);
            } finally {
                inFlight.remove(sha, created);
            }
        });
        return created;
    }

    /**
     * Fetches and parses {@code /media/manifest.json} from the server.
     */
    public List<MediaAsset> fetchManifest(URI manifestUrl) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(manifestUrl)
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Manifest request failed with HTTP " + response.statusCode());
        }
        JsonObject root = GSON.fromJson(response.body(), JsonObject.class);
        List<MediaAsset> result = new ArrayList<>();
        if (root == null || !root.has("assets")) {
            return result;
        }
        for (JsonElement element : root.getAsJsonArray("assets")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();
            String id = obj.get("id").getAsString();
            String sha = obj.get("sha256").getAsString().toLowerCase(Locale.ROOT);
            if (!ServerMediaStore.isValidId(id) || !isValidSha256(sha)) {
                continue;
            }
            String mimeType = obj.get("mimeType").getAsString();
            String extension = obj.get("extension").getAsString();
            long sizeBytes = obj.get("sizeBytes").getAsLong();
            long uploadedAtMs = obj.has("uploadedAtMs") ? obj.get("uploadedAtMs").getAsLong() : 0L;
            String uploadedBy = obj.has("uploadedBy") ? obj.get("uploadedBy").getAsString() : "";
            result.add(new MediaAsset(id, sha, mimeType, extension, sizeBytes, uploadedAtMs, uploadedBy));
        }
        return result;
    }

    public long totalSizeBytes() {
        synchronized (lock) {
            return entries.values().stream().mapToLong(CacheEntry::sizeBytes).sum();
        }
    }

    public int entryCount() {
        return entries.size();
    }

    public int inFlightCount() {
        return inFlight.size();
    }

    public void clear() throws IOException {
        synchronized (lock) {
            for (String sha : entries.keySet()) {
                Path blob = safeBlobPath(sha);
                if (blob != null) {
                    Files.deleteIfExists(blob);
                }
            }
            entries.clear();
            saveIndex();
        }
    }

    private Path downloadAndCommit(URI mediaUrl, String expectedSha256, long maxFileBytes)
            throws IOException, InterruptedException {
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(".dl-" + expectedSha256 + "-" + System.nanoTime() + ".tmp");
        try {
            HttpRequest request = HttpRequest.newBuilder(mediaUrl)
                    .timeout(Duration.ofSeconds(60))
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                try (InputStream body = response.body()) {
                    body.readNBytes(1024);
                }
                throw new IOException("Media download failed with HTTP " + response.statusCode() + " for " + mediaUrl);
            }
            String mimeType = response.headers().firstValue("Content-Type").orElse("application/octet-stream");
            int semi = mimeType.indexOf(';');
            if (semi >= 0) {
                mimeType = mimeType.substring(0, semi).trim();
            }

            long written = 0L;
            MessageDigest digest = newSha256();
            byte[] buf = new byte[COPY_BUFFER_BYTES];
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(tmp)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (n == 0) {
                        continue;
                    }
                    written += n;
                    if (written > maxFileBytes) {
                        throw new IOException("Downloaded media exceeds maxFileBytes limit (" + maxFileBytes + ")");
                    }
                    digest.update(buf, 0, n);
                    out.write(buf, 0, n);
                }
            }
            if (written == 0L) {
                throw new IOException("Downloaded media is empty: " + mediaUrl);
            }
            String actualSha = HEX.formatHex(digest.digest());
            if (!actualSha.equals(expectedSha256)) {
                throw new IOException("SHA-256 mismatch for " + mediaUrl
                        + " (expected " + expectedSha256 + ", got " + actualSha + ")");
            }

            synchronized (lock) {
                Path target = safeBlobPath(expectedSha256);
                if (target == null) {
                    throw new IOException("Invalid target cache path");
                }
                moveAtomic(tmp, target);
                tmp = null;
                long now = System.currentTimeMillis();
                long maxExisting = entries.values().stream().mapToLong(CacheEntry::lastAccessMs).max().orElse(0L);
                if (now <= maxExisting) {
                    now = maxExisting + 1L;
                }
                entries.put(expectedSha256, new CacheEntry(expectedSha256, mimeType, written, now));
                evictIfNeededLocked(expectedSha256);
                saveIndex();
                return target;
            }
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
        }
    }

    private void evictIfNeededLocked(String pinnedSha) {
        long total = entries.values().stream().mapToLong(CacheEntry::sizeBytes).sum();
        if (total <= maxCacheBytes) {
            return;
        }
        List<CacheEntry> oldestFirst = entries.values().stream()
                .filter(e -> !e.sha256().equals(pinnedSha))
                .sorted(Comparator.comparingLong(CacheEntry::lastAccessMs).thenComparing(CacheEntry::sha256))
                .toList();
        for (CacheEntry victim : oldestFirst) {
            if (total <= maxCacheBytes) {
                break;
            }
            entries.remove(victim.sha256());
            total -= victim.sizeBytes();
            Path blob = safeBlobPath(victim.sha256());
            if (blob != null) {
                try {
                    Files.deleteIfExists(blob);
                } catch (IOException e) {
                    LOGGER.warn("Failed to delete evicted media cache file {}", blob, e);
                }
            }
        }
    }

    private void loadIndex() {
        if (Files.notExists(indexPath)) {
            return;
        }
        try {
            JsonObject root = GSON.fromJson(Files.readString(indexPath), JsonObject.class);
            if (root == null || !root.has("entries")) {
                return;
            }
            synchronized (lock) {
                for (JsonElement element : root.getAsJsonArray("entries")) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject obj = element.getAsJsonObject();
                    String sha = normalizeSha256(obj.get("sha256").getAsString());
                    if (sha == null) {
                        continue;
                    }
                    Path blob = safeBlobPath(sha);
                    if (blob == null || !Files.isRegularFile(blob)) {
                        continue;
                    }
                    long size = obj.get("sizeBytes").getAsLong();
                    if (Files.size(blob) != size) {
                        continue;
                    }
                    String mimeType = obj.has("mimeType") ? obj.get("mimeType").getAsString() : "application/octet-stream";
                    long lastAccessMs = obj.has("lastAccessMs") ? obj.get("lastAccessMs").getAsLong() : 0L;
                    entries.put(sha, new CacheEntry(sha, mimeType, size, lastAccessMs));
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read client media cache index {}; starting fresh", indexPath, e);
        }
    }

    private void saveIndexQuietly() {
        try {
            saveIndex();
        } catch (IOException e) {
            LOGGER.warn("Could not persist client media cache index {}", indexPath, e);
        }
    }

    private void saveIndex() throws IOException {
        Files.createDirectories(cacheDir);
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray list = new JsonArray();
        entries.values().stream()
                .sorted(Comparator.comparingLong(CacheEntry::lastAccessMs).reversed())
                .forEach(entry -> {
                    JsonObject obj = new JsonObject();
                    obj.addProperty("sha256", entry.sha256());
                    obj.addProperty("mimeType", entry.mimeType());
                    obj.addProperty("sizeBytes", entry.sizeBytes());
                    obj.addProperty("lastAccessMs", entry.lastAccessMs());
                    list.add(obj);
                });
        root.add("entries", list);
        Path tmp = cacheDir.resolve(".index-" + System.nanoTime() + ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(root));
            moveAtomic(tmp, indexPath);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private Path safeBlobPath(String sha256) {
        if (!isValidSha256(sha256)) {
            return null;
        }
        Path candidate = cacheDir.resolve(sha256 + ".bin").normalize();
        if (!candidate.startsWith(cacheDir) || candidate.equals(cacheDir)) {
            return null;
        }
        return candidate;
    }

    private static String normalizeSha256(String sha256) {
        if (sha256 == null) {
            return null;
        }
        String lower = sha256.trim().toLowerCase(Locale.ROOT);
        return SHA256_PATTERN.matcher(lower).matches() ? lower : null;
    }

    private static void moveAtomic(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

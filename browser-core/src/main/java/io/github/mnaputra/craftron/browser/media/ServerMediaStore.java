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
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Thread-safe disk store for server-hosted signage media assets and {@code manifest.json}.
 * <p>
 * Validates asset IDs against path traversal, checks magic bytes on upload and scan, streams directly to disk
 * with SHA-256 hashing, and enforces per-file and total storage quotas without buffering whole files in memory.
 */
public final class ServerMediaStore {
    public static final String MANIFEST_FILE = "manifest.json";
    private static final Logger LOGGER = LoggerFactory.getLogger("CraftronMediaStore");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final int COPY_BUFFER_BYTES = 64 * 1024;
    private static final int CODEC_SCAN_BYTES = 64 * 1024;
    private static final byte[][] PROPRIETARY_MP4_MARKERS = {
            "avc1".getBytes(StandardCharsets.US_ASCII),
            "avc3".getBytes(StandardCharsets.US_ASCII),
            "hev1".getBytes(StandardCharsets.US_ASCII),
            "hvc1".getBytes(StandardCharsets.US_ASCII)
    };
    private static final HexFormat HEX = HexFormat.of();

    private final Path rootDir;
    private final Path manifestPath;
    private final long maxFileBytes;
    private final long maxTotalBytes;
    private final Map<String, MediaAsset> assets = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();

    public static final class MediaStoreException extends IOException {
        private final int statusCode;

        public MediaStoreException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public MediaStoreException(int statusCode, String message, Throwable cause) {
            super(message, cause);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }

    public ServerMediaStore(Path rootDir, long maxFileBytes, long maxTotalBytes) {
        this.rootDir = rootDir.toAbsolutePath().normalize();
        this.manifestPath = this.rootDir.resolve(MANIFEST_FILE);
        this.maxFileBytes = Math.max(1L, maxFileBytes);
        this.maxTotalBytes = Math.max(this.maxFileBytes, maxTotalBytes);
    }

    public Path rootDir() {
        return rootDir;
    }

    public long maxFileBytes() {
        return maxFileBytes;
    }

    public long maxTotalBytes() {
        return maxTotalBytes;
    }

    public static boolean isValidId(String id) {
        return id != null && VALID_ID.matcher(id).matches();
    }

    public static String sanitizeId(String raw) {
        if (raw == null) {
            return "";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(Math.min(64, lower.length()));
        boolean lastDash = false;
        for (int i = 0; i < lower.length() && out.length() < 64; i++) {
            char c = lower.charAt(i);
            boolean alnum = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            boolean sep = c == '_' || c == '-';
            if (alnum) {
                out.append(c);
                lastDash = false;
            } else if ((sep || c == ' ' || c == '.') && !out.isEmpty() && !lastDash) {
                out.append('-');
                lastDash = true;
            }
        }
        while (!out.isEmpty() && (out.charAt(out.length() - 1) == '-' || out.charAt(out.length() - 1) == '_')) {
            out.deleteCharAt(out.length() - 1);
        }
        String result = out.toString();
        return isValidId(result) ? result : "";
    }

    /**
     * Loads {@code manifest.json}, drops missing files, and indexes valid media files placed manually in {@link #rootDir}.
     */
    public int scanDirectory() throws IOException {
        synchronized (writeLock) {
            Files.createDirectories(rootDir);
            Map<String, MediaAsset> next = new ConcurrentHashMap<>();
            Map<String, MediaAsset> loaded = readManifestFile();
            Map<String, MediaAsset> byFileName = new ConcurrentHashMap<>();

            for (MediaAsset asset : loaded.values()) {
                Path file = safeResolve(asset.fileName());
                if (file == null || !Files.isRegularFile(file)) {
                    continue;
                }
                long actualSize = Files.size(file);
                if (actualSize == asset.sizeBytes() && actualSize > 0 && actualSize <= maxFileBytes) {
                    next.put(asset.id(), asset);
                    byFileName.put(asset.fileName(), asset);
                    warnIfProprietaryMp4(asset.id(), asset.fileName(), asset.mimeType(), file);
                }
            }

            long runningTotal = next.values().stream().mapToLong(MediaAsset::sizeBytes).sum();
            try (Stream<Path> listing = Files.list(rootDir)) {
                List<Path> files = listing
                        .filter(Files::isRegularFile)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .toList();
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (MANIFEST_FILE.equals(name) || name.startsWith(".upload-") || name.endsWith(".tmp")) {
                        continue;
                    }
                    if (byFileName.containsKey(name)) {
                        continue;
                    }
                    long size = Files.size(file);
                    if (size <= 0 || size > maxFileBytes) {
                        LOGGER.warn("Skipping {} in craftron-media: size {} bytes outside limit {}", name, size, maxFileBytes);
                        continue;
                    }
                    if (runningTotal + size > maxTotalBytes) {
                        LOGGER.warn("Skipping {} in craftron-media: total storage quota {} bytes exceeded", name, maxTotalBytes);
                        continue;
                    }
                    byte[] header = new byte[MediaType.HEADER_BYTES_NEEDED];
                    int read = readHeader(file, header);
                    Optional<MediaType> detected = MediaType.detect(header, read);
                    if (detected.isEmpty()) {
                        LOGGER.warn("Skipping {} in craftron-media: unsupported or invalid media header", name);
                        continue;
                    }
                    int dot = name.lastIndexOf('.');
                    String stem = dot > 0 ? name.substring(0, dot) : name;
                    String id = sanitizeId(stem);
                    if (id.isEmpty()) {
                        LOGGER.warn("Skipping {} in craftron-media: filename cannot produce a valid asset ID", name);
                        continue;
                    }
                    if (next.containsKey(id)) {
                        LOGGER.warn("Skipping {} in craftron-media: duplicate asset ID '{}'", name, id);
                        continue;
                    }
                    MediaType type = detected.get();
                    String expectedExt = type.extension();
                    if (!name.equals(id + "." + expectedExt)) {
                        Path canonical = safeResolve(id + "." + expectedExt);
                        if (canonical != null && Files.notExists(canonical)) {
                            moveAtomic(file, canonical);
                            file = canonical;
                        } else if (!name.endsWith("." + expectedExt)) {
                            LOGGER.warn("Skipping {} in craftron-media: extension mismatch for detected type {}", name, type);
                            continue;
                        }
                    }
                    String actualFileName = file.getFileName().toString();
                    String ext = actualFileName.contains(".")
                            ? actualFileName.substring(actualFileName.lastIndexOf('.') + 1)
                            : expectedExt;
                    String sha256 = sha256OfFile(file);
                    long mtime = Files.getLastModifiedTime(file).toMillis();
                    MediaAsset asset = new MediaAsset(id, sha256, type.mimeType(), ext, size, mtime, "filesystem");
                    next.put(id, asset);
                    runningTotal += size;
                    warnIfProprietaryMp4(id, actualFileName, type.mimeType(), file);
                }
            }

            assets.clear();
            assets.putAll(next);
            writeManifestFile();
            return assets.size();
        }
    }

    /**
     * Streams a new or replacement media asset into the store, validating ID, MIME magic bytes, and quotas.
     */
    public MediaAsset put(String id, InputStream input, long declaredLength, String uploadedBy) throws IOException {
        if (!isValidId(id)) {
            throw new MediaStoreException(400, "Invalid media ID (must match [a-z0-9][a-z0-9_-]{0,63})");
        }
        if (declaredLength >= 0 && declaredLength > maxFileBytes) {
            throw new MediaStoreException(413, "File exceeds maxMediaFileMb limit (" + maxFileBytes + " bytes)");
        }
        Files.createDirectories(rootDir);
        Path tmp = safeResolve(".upload-" + id + "-" + System.nanoTime() + ".tmp");
        if (tmp == null) {
            throw new MediaStoreException(400, "Invalid target path");
        }

        byte[] header = new byte[MediaType.HEADER_BYTES_NEEDED];
        int headerLen = 0;
        long written = 0L;
        String sha256;
        try {
            MessageDigest digest = newSha256();
            byte[] buf = new byte[COPY_BUFFER_BYTES];
            try (OutputStream out = Files.newOutputStream(tmp)) {
                int n;
                while ((n = input.read(buf)) != -1) {
                    if (n == 0) {
                        continue;
                    }
                    written += n;
                    if (written > maxFileBytes) {
                        throw new MediaStoreException(413, "File exceeds maxMediaFileMb limit (" + maxFileBytes + " bytes)");
                    }
                    if (headerLen < header.length) {
                        int copy = Math.min(header.length - headerLen, n);
                        System.arraycopy(buf, 0, header, headerLen, copy);
                        headerLen += copy;
                    }
                    digest.update(buf, 0, n);
                    out.write(buf, 0, n);
                }
            }
            if (written == 0L) {
                throw new MediaStoreException(400, "Empty upload payload");
            }
            Optional<MediaType> detected = MediaType.detect(header, headerLen);
            if (detected.isEmpty()) {
                throw new MediaStoreException(415, "Unsupported media format (magic bytes rejected)");
            }
            sha256 = HEX.formatHex(digest.digest());
            MediaType type = detected.get();

            synchronized (writeLock) {
                MediaAsset previous = assets.get(id);
                long previousSize = previous != null ? previous.sizeBytes() : 0L;
                long newTotal = totalSizeBytesLocked() - previousSize + written;
                if (newTotal > maxTotalBytes) {
                    throw new MediaStoreException(507, "Server media storage quota exceeded (" + maxTotalBytes + " bytes)");
                }
                Path target = safeResolve(id + "." + type.extension());
                if (target == null) {
                    throw new MediaStoreException(400, "Invalid target path");
                }
                moveAtomic(tmp, target);
                tmp = null;
                if (previous != null && !previous.extension().equals(type.extension())) {
                    Path oldFile = safeResolve(previous.fileName());
                    if (oldFile != null) {
                        Files.deleteIfExists(oldFile);
                    }
                }
                MediaAsset asset = new MediaAsset(
                        id, sha256, type.mimeType(), type.extension(), written, System.currentTimeMillis(), uploadedBy);
                assets.put(id, asset);
                writeManifestFile();
                warnIfProprietaryMp4(id, asset.fileName(), asset.mimeType(), target);
                return asset;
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

    public Optional<MediaAsset> get(String id) {
        if (!isValidId(id)) {
            return Optional.empty();
        }
        return Optional.ofNullable(assets.get(id));
    }

    public Optional<Path> resolveFile(String id) {
        MediaAsset asset = isValidId(id) ? assets.get(id) : null;
        if (asset == null) {
            return Optional.empty();
        }
        Path resolved = safeResolve(asset.fileName());
        if (resolved == null || !Files.isRegularFile(resolved)) {
            return Optional.empty();
        }
        return Optional.of(resolved);
    }

    public List<MediaAsset> list() {
        return assets.values().stream()
                .sorted(Comparator.comparing(MediaAsset::id))
                .toList();
    }

    public int assetCount() {
        return assets.size();
    }

    public long totalSizeBytes() {
        synchronized (writeLock) {
            return totalSizeBytesLocked();
        }
    }

    public boolean delete(String id) throws IOException {
        if (!isValidId(id)) {
            return false;
        }
        synchronized (writeLock) {
            MediaAsset removed = assets.remove(id);
            if (removed == null) {
                return false;
            }
            Path file = safeResolve(removed.fileName());
            if (file != null) {
                Files.deleteIfExists(file);
            }
            writeManifestFile();
            return true;
        }
    }

    public String manifestJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray items = new JsonArray();
        for (MediaAsset asset : list()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", asset.id());
            obj.addProperty("sha256", asset.sha256());
            obj.addProperty("mimeType", asset.mimeType());
            obj.addProperty("extension", asset.extension());
            obj.addProperty("sizeBytes", asset.sizeBytes());
            obj.addProperty("uploadedAtMs", asset.uploadedAtMs());
            obj.addProperty("uploadedBy", asset.uploadedBy());
            items.add(obj);
        }
        root.add("assets", items);
        return GSON.toJson(root);
    }

    private long totalSizeBytesLocked() {
        return assets.values().stream().mapToLong(MediaAsset::sizeBytes).sum();
    }

    private Path safeResolve(String fileName) {
        if (fileName == null || fileName.isEmpty() || fileName.indexOf('\0') >= 0
                || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || fileName.contains("..")) {
            return null;
        }
        Path candidate = rootDir.resolve(fileName).normalize();
        if (!candidate.startsWith(rootDir) || candidate.equals(rootDir)) {
            return null;
        }
        return candidate;
    }

    private Map<String, MediaAsset> readManifestFile() {
        Map<String, MediaAsset> result = new ConcurrentHashMap<>();
        if (Files.notExists(manifestPath)) {
            return result;
        }
        try {
            JsonObject root = GSON.fromJson(Files.readString(manifestPath), JsonObject.class);
            if (root == null || !root.has("assets")) {
                return result;
            }
            for (JsonElement element : root.getAsJsonArray("assets")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                String id = obj.get("id").getAsString();
                if (!isValidId(id)) {
                    continue;
                }
                String sha256 = obj.get("sha256").getAsString();
                String mimeType = obj.get("mimeType").getAsString();
                String extension = obj.get("extension").getAsString();
                long sizeBytes = obj.get("sizeBytes").getAsLong();
                long uploadedAtMs = obj.has("uploadedAtMs") ? obj.get("uploadedAtMs").getAsLong() : 0L;
                String uploadedBy = obj.has("uploadedBy") ? obj.get("uploadedBy").getAsString() : "";
                result.put(id, new MediaAsset(id, sha256, mimeType, extension, sizeBytes, uploadedAtMs, uploadedBy));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {}; rescanning media folder", manifestPath, e);
        }
        return result;
    }

    private void writeManifestFile() throws IOException {
        Path tmp = safeResolve(".manifest-" + System.nanoTime() + ".tmp");
        if (tmp == null) {
            return;
        }
        try {
            Files.writeString(tmp, manifestJson());
            moveAtomic(tmp, manifestPath);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void moveAtomic(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void warnIfProprietaryMp4(String id, String fileName, String mimeType, Path file) {
        if (MediaType.MP4.mimeType().equalsIgnoreCase(mimeType) && looksLikeProprietaryMp4Codec(file)) {
            LOGGER.warn("Media asset '{}' ({}) uses H.264/HEVC which open-source JCEF Chromium cannot decode; "
                    + "re-encode to WebM (VP9/AV1 + Opus) for in-game playback.", id, fileName);
        }
    }

    static boolean looksLikeProprietaryMp4Codec(Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            if (size <= 0) {
                return false;
            }
            int headLen = (int) Math.min(CODEC_SCAN_BYTES, size);
            byte[] head = new byte[headLen];
            readFully(channel, 0L, head);
            if (containsAnyMarker(head)) {
                return true;
            }
            if (size > CODEC_SCAN_BYTES) {
                int tailLen = (int) Math.min(CODEC_SCAN_BYTES, size - headLen);
                byte[] tail = new byte[tailLen];
                readFully(channel, size - tailLen, tail);
                return containsAnyMarker(tail);
            }
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void readFully(FileChannel channel, long position, byte[] target) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(target);
        long pos = position;
        while (buffer.hasRemaining()) {
            int n = channel.read(buffer, pos);
            if (n < 0) {
                break;
            }
            pos += n;
        }
    }

    private static boolean containsAnyMarker(byte[] data) {
        for (byte[] marker : PROPRIETARY_MP4_MARKERS) {
            outer:
            for (int i = 0; i <= data.length - marker.length; i++) {
                for (int j = 0; j < marker.length; j++) {
                    if (data[i + j] != marker[j]) {
                        continue outer;
                    }
                }
                return true;
            }
        }
        return false;
    }

    private static int readHeader(Path file, byte[] header) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            int offset = 0;
            while (offset < header.length) {
                int n = in.read(header, offset, header.length - offset);
                if (n < 0) {
                    break;
                }
                offset += n;
            }
            return offset;
        }
    }

    private static String sha256OfFile(Path file) throws IOException {
        MessageDigest digest = newSha256();
        byte[] buf = new byte[COPY_BUFFER_BYTES];
        try (DigestInputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            while (in.read(buf) != -1) {
                // Consume to hash
            }
        }
        return HEX.formatHex(digest.digest());
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

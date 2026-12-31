package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.media.MediaAsset;
import io.github.mnaputra.craftron.browser.media.MediaHttpServer;
import io.github.mnaputra.craftron.browser.media.MediaType;
import io.github.mnaputra.craftron.browser.media.NativeImageDecoder;
import io.github.mnaputra.craftron.browser.media.SignageUri;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Zero-Chromium playback coordinator for a single Videotron displaying a {@link SignageUri}.
 * <p>
 * Fetches the server manifest with a short shared TTL cache, downloads media via {@link ClientMediaManager}
 * (SHA-256 disk cache with LRU eviction), decodes PNG/JPEG/GIF off the render thread using
 * {@link NativeImageDecoder}, and paints directly into its own {@link BrowserFrameBuffer}.
 */
final class SignagePlayback {
    private static final long MANIFEST_TTL_MS = 15_000L;
    private static final int CARD_WIDTH = 512;
    private static final int CARD_HEIGHT = 288;

    private record CachedManifest(Map<String, MediaAsset> byId, long fetchedAtMs) {}

    private static final Map<String, CachedManifest> MANIFEST_CACHE = new ConcurrentHashMap<>();
    private static final Object MANIFEST_LOCK = new Object();

    private final BrowserFrameBuffer frameBuffer = new BrowserFrameBuffer(256, 144);
    private final AtomicLong requestGen = new AtomicLong(0L);

    private String loadedKey;
    private int appliedReloadNonce = -1;
    private boolean lastEnabled = true;

    private volatile NativeImageDecoder.DecodedImage decoded;
    private volatile String resolvedVideoUrl;
    private volatile int frameIndex = 0;
    private volatile long lastFrameSwitchMs = 0L;
    private volatile int[] lastCardPixels;
    private volatile int lastCardW = CARD_WIDTH;
    private volatile int lastCardH = CARD_HEIGHT;

    BrowserFrameBuffer frameBuffer() {
        return frameBuffer;
    }

    String resolvedVideoUrl() {
        return resolvedVideoUrl;
    }

    static void invalidateManifest(String baseUrl) {
        if (baseUrl != null) {
            MANIFEST_CACHE.remove(baseUrl);
        }
    }

    void update(
            SignageUri uri,
            VideotronResolution resolution,
            VideotronBrightness brightness,
            int reloadNonce,
            boolean enabled,
            String baseUrl,
            long maxFileBytes
    ) {
        boolean colorChanged = frameBuffer.setColorAdjust(brightness.brightness(), brightness.contrast());
        if (colorChanged) {
            repaintCurrentFrame();
        }

        if (!enabled) {
            if (lastEnabled || frameBuffer.generation() == 0L) {
                lastEnabled = false;
                decoded = null;
                resolvedVideoUrl = null;
                requestGen.incrementAndGet();
                loadedKey = null;
                paintCard(CARD_WIDTH, CARD_HEIGHT, "SIGNAGE",
                        "Media Signage Disabled",
                        "Enable enableMediaSignage in craftron-server.json");
            }
            return;
        }
        lastEnabled = true;

        String mediaId = selectActiveMediaId(uri);
        int targetW = Math.clamp(resolution.width(), 64, NativeImageDecoder.MAX_WIDTH);
        int targetH = Math.clamp(resolution.height(), 48, NativeImageDecoder.MAX_HEIGHT);
        String key = baseUrl + "|" + mediaId + "|" + targetW + "x" + targetH;
        boolean reloadChanged = (appliedReloadNonce != -1 && appliedReloadNonce != reloadNonce);
        appliedReloadNonce = reloadNonce;

        if (!key.equals(loadedKey) || reloadChanged) {
            loadedKey = key;
            if (reloadChanged) {
                invalidateManifest(baseUrl);
            }
            long gen = requestGen.incrementAndGet();
            if (decoded == null && frameBuffer.generation() == 0L) {
                paintCard(CARD_WIDTH, CARD_HEIGHT, "SIGNAGE",
                        "Loading: " + mediaId,
                        "Downloading from server media store...");
            }
            startLoad(gen, baseUrl, mediaId, targetW, targetH, maxFileBytes, reloadChanged);
        }

        NativeImageDecoder.DecodedImage current = decoded;
        if (current != null && current.isAnimated()) {
            long now = System.currentTimeMillis();
            List<NativeImageDecoder.Frame> frames = current.frames();
            int idx = Math.floorMod(frameIndex, frames.size());
            if (now - lastFrameSwitchMs >= frames.get(idx).delayMs()) {
                idx = (idx + 1) % frames.size();
                frameIndex = idx;
                lastFrameSwitchMs = now;
                frameBuffer.updateFromBgraInts(frames.get(idx).pixels(), current.width(), current.height());
            }
        }
    }

    void showStatusCard(VideotronBrightness brightness, String badge, String title, String subtitle) {
        boolean colorChanged = frameBuffer.setColorAdjust(brightness.brightness(), brightness.contrast());
        String key = "card|" + badge + "|" + title + "|" + subtitle;
        if (!key.equals(loadedKey) || colorChanged || frameBuffer.generation() == 0L) {
            loadedKey = key;
            decoded = null;
            resolvedVideoUrl = null;
            requestGen.incrementAndGet();
            paintCard(CARD_WIDTH, CARD_HEIGHT, badge, title, subtitle);
        }
    }

    void reset() {
        requestGen.incrementAndGet();
        decoded = null;
        resolvedVideoUrl = null;
        lastCardPixels = null;
        loadedKey = null;
        appliedReloadNonce = -1;
        lastEnabled = true;
        frameIndex = 0;
        lastFrameSwitchMs = 0L;
    }

    private void startLoad(
            long gen,
            String baseUrl,
            String mediaId,
            int targetW,
            int targetH,
            long maxFileBytes,
            boolean forceManifestRefresh
    ) {
        Thread.ofVirtual().name("Craftron-Signage-" + mediaId).start(() -> {
            try {
                boolean[] wasWarm = new boolean[1];
                Map<String, MediaAsset> manifest = loadManifest(baseUrl, forceManifestRefresh, wasWarm);
                MediaAsset asset = manifest.get(mediaId);
                if (asset == null && wasWarm[0] && !forceManifestRefresh) {
                    manifest = loadManifest(baseUrl, true, wasWarm);
                    asset = manifest.get(mediaId);
                }
                if (!isCurrent(gen)) {
                    return;
                }
                if (asset == null) {
                    decoded = null;
                    resolvedVideoUrl = null;
                    paintCard(CARD_WIDTH, CARD_HEIGHT, "NOT FOUND",
                            "Media not found: " + mediaId,
                            "Place file in server craftron-media/");
                    return;
                }

                MediaType mediaType = MediaType.fromMimeType(asset.mimeType()).orElse(null);
                if (mediaType != null && mediaType.isVideo()) {
                    decoded = null;
                    resolvedVideoUrl = MediaHttpServer.signageVideoPlayerUrl(baseUrl, mediaId);
                    paintCard(CARD_WIDTH, CARD_HEIGHT, "SIGNAGE VIDEO",
                            "Starting video: " + mediaId,
                            "Syncing to server clock...");
                    return;
                }
                if (mediaType == null) {
                    decoded = null;
                    resolvedVideoUrl = null;
                    paintCard(CARD_WIDTH, CARD_HEIGHT, "UNSUPPORTED",
                            "Unsupported media: " + mediaId,
                            asset.mimeType());
                    return;
                }

                resolvedVideoUrl = null;
                Path cachedFile = ClientMediaManager.getInstance()
                        .ensureCached(baseUrl, asset, maxFileBytes)
                        .join();
                if (!isCurrent(gen)) {
                    return;
                }
                NativeImageDecoder.DecodedImage img = NativeImageDecoder.decode(cachedFile, mediaType, targetW, targetH);
                if (!isCurrent(gen)) {
                    return;
                }
                lastCardPixels = null;
                decoded = img;
                frameIndex = 0;
                lastFrameSwitchMs = System.currentTimeMillis();
                frameBuffer.updateFromBgraInts(img.frames().getFirst().pixels(), img.width(), img.height());
            } catch (Exception e) {
                if (!isCurrent(gen)) {
                    return;
                }
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                String msg = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                CraftronConstants.LOGGER.warn("Failed to load signage media '{}' from {}: {}", mediaId, baseUrl, msg);
                decoded = null;
                resolvedVideoUrl = null;
                paintCard(CARD_WIDTH, CARD_HEIGHT, "ERROR",
                        "Failed to load: " + mediaId,
                        msg);
            }
        });
    }

    private boolean isCurrent(long gen) {
        return requestGen.get() == gen;
    }

    private void repaintCurrentFrame() {
        NativeImageDecoder.DecodedImage current = decoded;
        if (current != null) {
            int idx = Math.floorMod(frameIndex, current.frames().size());
            frameBuffer.updateFromBgraInts(current.frames().get(idx).pixels(), current.width(), current.height());
            return;
        }
        int[] card = lastCardPixels;
        if (card != null) {
            frameBuffer.updateFromBgraInts(card, lastCardW, lastCardH);
        }
    }

    private void paintCard(int width, int height, String badge, String title, String subtitle) {
        int[] pixels = NativeImageDecoder.renderStatusCard(width, height, badge, title, subtitle);
        lastCardPixels = pixels;
        lastCardW = width;
        lastCardH = height;
        frameBuffer.updateFromBgraInts(pixels, width, height);
    }

    private static String selectActiveMediaId(SignageUri uri) {
        if (uri.kind() == SignageUri.Kind.MEDIA || uri.mediaIds().size() == 1) {
            return uri.primaryId();
        }
        long step = System.currentTimeMillis() / (uri.intervalSeconds() * 1000L);
        int idx = Math.floorMod(step, uri.mediaIds().size());
        return uri.mediaIds().get(idx);
    }

    private static Map<String, MediaAsset> loadManifest(String baseUrl, boolean forceRefresh, boolean[] wasWarmOut)
            throws IOException, InterruptedException {
        long now = System.currentTimeMillis();
        CachedManifest cached = MANIFEST_CACHE.get(baseUrl);
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs() < MANIFEST_TTL_MS) {
            wasWarmOut[0] = true;
            return cached.byId();
        }
        synchronized (MANIFEST_LOCK) {
            now = System.currentTimeMillis();
            cached = MANIFEST_CACHE.get(baseUrl);
            if (!forceRefresh && cached != null && now - cached.fetchedAtMs() < MANIFEST_TTL_MS) {
                wasWarmOut[0] = true;
                return cached.byId();
            }
            wasWarmOut[0] = false;
            URI manifestUri = URI.create(baseUrl + "/media/manifest.json");
            List<MediaAsset> assets = ClientMediaManager.getInstance().cache().fetchManifest(manifestUri);
            Map<String, MediaAsset> byId = new HashMap<>(assets.size());
            for (MediaAsset asset : assets) {
                byId.put(asset.id(), asset);
            }
            MANIFEST_CACHE.put(baseUrl, new CachedManifest(Map.copyOf(byId), System.currentTimeMillis()));
            return byId;
        }
    }
}

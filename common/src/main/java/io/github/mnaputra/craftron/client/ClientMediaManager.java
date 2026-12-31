package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.browser.media.ClientMediaCache;
import io.github.mnaputra.craftron.browser.media.MediaAsset;
import io.github.mnaputra.craftron.platform.CraftronServices;

import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Client-side owner of Craftron's local SHA-256 media disk cache ({@code craftron/media-cache/}).
 */
public final class ClientMediaManager {
    private static final long BYTES_PER_MIB = 1024L * 1024L;
    private static volatile ClientMediaManager instance;

    private final ClientMediaCache cache;

    private ClientMediaManager(ClientMediaCache cache) {
        this.cache = cache;
    }

    public static ClientMediaManager getInstance() {
        ClientMediaManager current = instance;
        if (current != null) {
            return current;
        }
        synchronized (ClientMediaManager.class) {
            if (instance == null) {
                Path gameDir = CraftronServices.PLATFORM.getGameDirectory();
                CraftronClientConfig cfg = CraftronClientConfig.load(
                        gameDir.resolve("config").resolve("craftron-client.json"));
                Path cacheDir = gameDir.resolve("craftron").resolve("media-cache");
                instance = new ClientMediaManager(new ClientMediaCache(cacheDir, cfg.mediaCacheMaxMb() * BYTES_PER_MIB));
            }
            return instance;
        }
    }

    public ClientMediaCache cache() {
        return cache;
    }

    public Optional<Path> getCached(String sha256) {
        return cache.getCached(sha256);
    }

    public CompletableFuture<Path> ensureCached(String baseUrl, MediaAsset asset, long maxFileBytes) {
        String normalizedBase = trimTrailingSlashes(baseUrl);
        URI url = URI.create(normalizedBase + "/media/" + asset.id());
        return cache.fetchOrGet(url, asset.sha256(), maxFileBytes);
    }

    public static String resolveMediaBaseUrl(String publicBaseUrl, String serverHost, int mediaHttpPort) {
        String trimmed = publicBaseUrl == null ? "" : trimTrailingSlashes(publicBaseUrl);
        if (!trimmed.isEmpty()) {
            return trimmed;
        }
        String host = (serverHost == null || serverHost.isBlank()) ? "127.0.0.1" : serverHost.trim();
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return "http://" + host + ":" + mediaHttpPort;
    }

    private static String trimTrailingSlashes(String value) {
        String s = value.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}

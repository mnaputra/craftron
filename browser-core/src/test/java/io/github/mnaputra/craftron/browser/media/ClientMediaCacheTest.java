package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientMediaCacheTest {
    @TempDir
    Path tempDir;

    private static byte[] samplePng(int seed, int extraBytes) {
        byte[] header = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] data = new byte[header.length + extraBytes];
        System.arraycopy(header, 0, data, 0, header.length);
        for (int i = header.length; i < data.length; i++) {
            data[i] = (byte) ((i + seed * 31) & 0xFF);
        }
        return data;
    }

    @Test
    void downloadsVerifiesSha256CachesOfflineAndFetchesManifest() throws Exception {
        Path serverDir = tempDir.resolve("server");
        Path cacheDir = tempDir.resolve("cache");
        ServerMediaStore store = new ServerMediaStore(serverDir, 1024 * 1024, 4 * 1024 * 1024);
        byte[] png = samplePng(1, 200);
        MediaAsset asset = store.put("banner1", new ByteArrayInputStream(png), png.length, "qa");

        String base;
        ClientMediaCache cache = new ClientMediaCache(cacheDir, 1024 * 1024);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "")) {
            server.start();
            base = "http://127.0.0.1:" + server.boundPort();

            List<MediaAsset> manifest = cache.fetchManifest(URI.create(base + "/media/manifest.json"));
            assertEquals(1, manifest.size());
            assertEquals("banner1", manifest.getFirst().id());
            assertEquals(asset.sha256(), manifest.getFirst().sha256());

            Path local = cache.fetchOrGet(URI.create(base + "/media/banner1"), asset.sha256(), 1024 * 1024).get();
            assertArrayEquals(png, Files.readAllBytes(local));
            assertEquals(1, cache.entryCount());
            assertEquals(png.length, cache.totalSizeBytes());
        }

        // Server is now closed — second fetch must serve purely from local disk cache
        Path offlineHit = cache.fetchOrGet(URI.create(base + "/media/banner1"), asset.sha256(), 1024 * 1024).get();
        assertArrayEquals(png, Files.readAllBytes(offlineHit));
    }

    @Test
    void rejectsSha256MismatchAndLeavesNoCorruptEntry() throws Exception {
        Path serverDir = tempDir.resolve("server");
        Path cacheDir = tempDir.resolve("cache");
        ServerMediaStore store = new ServerMediaStore(serverDir, 1024 * 1024, 4 * 1024 * 1024);
        byte[] png = samplePng(2, 64);
        store.put("ad_bad", new ByteArrayInputStream(png), png.length, "qa");

        String wrongSha = "0".repeat(64);
        ClientMediaCache cache = new ClientMediaCache(cacheDir, 1024 * 1024);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "")) {
            server.start();
            CompletableFuture<Path> failed = cache.fetchOrGet(
                    URI.create("http://127.0.0.1:" + server.boundPort() + "/media/ad_bad"),
                    wrongSha, 1024 * 1024);
            ExecutionException ex = assertThrows(ExecutionException.class, failed::get);
            assertTrue(ex.getCause().getMessage().contains("SHA-256 mismatch"));
            assertEquals(0, cache.entryCount());
            assertTrue(cache.getCached(wrongSha).isEmpty());
        }
    }

    @Test
    void deduplicatesConcurrentDownloadsForSameHash() throws Exception {
        Path serverDir = tempDir.resolve("server");
        Path cacheDir = tempDir.resolve("cache");
        ServerMediaStore store = new ServerMediaStore(serverDir, 1024 * 1024, 4 * 1024 * 1024);
        byte[] png = samplePng(3, 128);
        MediaAsset asset = store.put("shared", new ByteArrayInputStream(png), png.length, "qa");

        ClientMediaCache cache = new ClientMediaCache(cacheDir, 1024 * 1024);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "")) {
            server.start();
            URI url = URI.create("http://127.0.0.1:" + server.boundPort() + "/media/shared");
            CompletableFuture<Path> f1 = cache.fetchOrGet(url, asset.sha256(), 1024 * 1024);
            CompletableFuture<Path> f2 = cache.fetchOrGet(url, asset.sha256(), 1024 * 1024);
            assertSame(f1, f2);
            assertArrayEquals(png, Files.readAllBytes(f1.get()));
        }
    }

    @Test
    void evictsLeastRecentlyUsedEntriesWhenOverQuota() throws Exception {
        Path serverDir = tempDir.resolve("server");
        Path cacheDir = tempDir.resolve("cache");
        ServerMediaStore store = new ServerMediaStore(serverDir, 1024, 4096);
        byte[] a = samplePng(10, 92); // 100 bytes
        byte[] b = samplePng(20, 92); // 100 bytes
        byte[] c = samplePng(30, 92); // 100 bytes
        MediaAsset assetA = store.put("a", new ByteArrayInputStream(a), a.length, "qa");
        MediaAsset assetB = store.put("b", new ByteArrayInputStream(b), b.length, "qa");
        MediaAsset assetC = store.put("c", new ByteArrayInputStream(c), c.length, "qa");

        // Cap at 220 bytes so only 2 of the 3 entries fit
        ClientMediaCache cache = new ClientMediaCache(cacheDir, 220);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "")) {
            server.start();
            String base = "http://127.0.0.1:" + server.boundPort();
            cache.fetchOrGet(URI.create(base + "/media/a"), assetA.sha256(), 1024).get();
            cache.fetchOrGet(URI.create(base + "/media/b"), assetB.sha256(), 1024).get();
            // Touch 'a' so 'b' becomes the least recently used entry
            assertTrue(cache.getCached(assetA.sha256()).isPresent());
            cache.fetchOrGet(URI.create(base + "/media/c"), assetC.sha256(), 1024).get();
        }

        assertEquals(2, cache.entryCount());
        assertEquals(200, cache.totalSizeBytes());
        assertTrue(cache.getCached(assetA.sha256()).isPresent(), "Recently used 'a' must remain cached");
        assertTrue(cache.getCached(assetC.sha256()).isPresent(), "New entry 'c' must remain cached");
        assertTrue(cache.getCached(assetB.sha256()).isEmpty(), "LRU entry 'b' must be evicted");
    }
}

package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerMediaStoreTest {
    @TempDir
    Path tempDir;

    private static byte[] samplePng(int extraBytes) {
        byte[] header = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] data = new byte[header.length + extraBytes];
        System.arraycopy(header, 0, data, 0, header.length);
        for (int i = header.length; i < data.length; i++) {
            data[i] = (byte) (i & 0x7F);
        }
        return data;
    }

    private static byte[] sampleMp4(int extraBytes) {
        byte[] header = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] data = new byte[header.length + extraBytes];
        System.arraycopy(header, 0, data, 0, header.length);
        return data;
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    @Test
    void putsHashesAndDeletesAsset() throws Exception {
        ServerMediaStore store = new ServerMediaStore(tempDir, 1024, 2048);
        byte[] png = samplePng(40);
        MediaAsset asset = store.put("billboard_01", new ByteArrayInputStream(png), png.length, "tester");

        assertEquals("billboard_01", asset.id());
        assertEquals("image/png", asset.mimeType());
        assertEquals("png", asset.extension());
        assertEquals(png.length, asset.sizeBytes());
        assertEquals(sha256(png), asset.sha256());
        assertTrue(store.resolveFile("billboard_01").isPresent());
        assertTrue(Files.isRegularFile(tempDir.resolve(ServerMediaStore.MANIFEST_FILE)));

        assertTrue(store.delete("billboard_01"));
        assertFalse(store.delete("billboard_01"));
        assertTrue(store.get("billboard_01").isEmpty());
        assertEquals(0L, store.totalSizeBytes());
    }

    @Test
    void rejectsPathTraversalInvalidMimeAndQuotas() {
        ServerMediaStore store = new ServerMediaStore(tempDir, 100, 150);

        var badId = assertThrows(ServerMediaStore.MediaStoreException.class,
                () -> store.put("../secret", new ByteArrayInputStream(samplePng(10)), -1, "tester"));
        assertEquals(400, badId.statusCode());

        var badSlash = assertThrows(ServerMediaStore.MediaStoreException.class,
                () -> store.put("a/b", new ByteArrayInputStream(samplePng(10)), -1, "tester"));
        assertEquals(400, badSlash.statusCode());

        byte[] html = "<html>fake video</html>".getBytes(StandardCharsets.UTF_8);
        var badMime = assertThrows(ServerMediaStore.MediaStoreException.class,
                () -> store.put("fake_video", new ByteArrayInputStream(html), html.length, "tester"));
        assertEquals(415, badMime.statusCode());

        byte[] tooBig = samplePng(120);
        var overFile = assertThrows(ServerMediaStore.MediaStoreException.class,
                () -> store.put("big_ad", new ByteArrayInputStream(tooBig), -1, "tester"));
        assertEquals(413, overFile.statusCode());

        assertThrows(ServerMediaStore.MediaStoreException.class, () -> {
            store.put("first", new ByteArrayInputStream(samplePng(80)), -1, "tester");
            store.put("second", new ByteArrayInputStream(samplePng(80)), -1, "tester");
        });
        assertEquals(1, store.assetCount());
    }

    @Test
    void scanDirectoryIndexesManualFilesAndSkipsInvalidOnes() throws IOException {
        Files.write(tempDir.resolve("Promo Banner.mp4"), sampleMp4(32));
        Files.write(tempDir.resolve("invalid.mp4"), "not-a-video".getBytes(StandardCharsets.UTF_8));

        ServerMediaStore store = new ServerMediaStore(tempDir, 1024, 4096);
        int indexed = store.scanDirectory();
        assertEquals(1, indexed);
        MediaAsset asset = store.get("promo-banner").orElseThrow();
        assertEquals("video/mp4", asset.mimeType());
        assertEquals("mp4", asset.extension());
        assertTrue(Files.isRegularFile(tempDir.resolve("promo-banner.mp4")));
    }

    @Test
    void detectsProprietaryMp4Codecs() throws IOException {
        Path h264 = tempDir.resolve("h264.mp4");
        byte[] avc = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0, 'a', 'v', 'c', '1'};
        Files.write(h264, avc);
        assertTrue(ServerMediaStore.looksLikeProprietaryMp4Codec(h264));

        Path vp9 = tempDir.resolve("vp9.mp4");
        byte[] vp09 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0, 'v', 'p', '0', '9'};
        Files.write(vp9, vp09);
        assertFalse(ServerMediaStore.looksLikeProprietaryMp4Codec(vp9));
    }
}

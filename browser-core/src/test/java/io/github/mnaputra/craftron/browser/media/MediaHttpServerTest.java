package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaHttpServerTest {
    @TempDir
    Path tempDir;

    private static byte[] sampleMp4(int payloadSize) {
        byte[] header = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] data = new byte[header.length + payloadSize];
        System.arraycopy(header, 0, data, 0, header.length);
        for (int i = header.length; i < data.length; i++) {
            data[i] = (byte) (i % 251);
        }
        return data;
    }

    @Test
    void servesManifestFullRangeHeadEtagAndAuthProtectedAdminEndpoints() throws Exception {
        ServerMediaStore store = new ServerMediaStore(tempDir, 1024 * 1024, 4 * 1024 * 1024);
        byte[] payload = sampleMp4(500);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "secret-token")) {
            server.start();
            String base = "http://127.0.0.1:" + server.boundPort();
            HttpClient client = HttpClient.newHttpClient();

            // Health
            var health = client.send(HttpRequest.newBuilder(URI.create(base + "/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, health.statusCode());
            assertTrue(health.body().contains("\"status\":\"ok\""));

            // Unauthorized PUT rejected
            var noAuth = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(payload)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, noAuth.statusCode());

            // Authorized PUT succeeds
            var put = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("Authorization", "Bearer secret-token")
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(payload)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(201, put.statusCode());
            assertTrue(put.body().contains("\"mimeType\":\"video/mp4\""));

            // Manifest lists asset
            var manifest = client.send(HttpRequest.newBuilder(URI.create(base + "/media/manifest.json")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, manifest.statusCode());
            assertTrue(manifest.body().contains("\"id\": \"ad1\""));

            // Full GET
            var full = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, full.statusCode());
            assertEquals("bytes", full.headers().firstValue("Accept-Ranges").orElse(""));
            assertArrayEquals(payload, full.body());
            String etag = full.headers().firstValue("ETag").orElseThrow();

            // HEAD returns metadata without body
            var head = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, head.statusCode());
            assertEquals(Integer.toString(payload.length), head.headers().firstValue("Content-Length").orElse(""));
            assertEquals(0, head.body().length);

            // Range 206 Partial Content
            var partial = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("Range", "bytes=10-59").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, partial.statusCode());
            assertEquals("bytes 10-59/" + payload.length, partial.headers().firstValue("Content-Range").orElse(""));
            assertArrayEquals(Arrays.copyOfRange(payload, 10, 60), partial.body());

            // Unsatisfiable range -> 416
            var unsat = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("Range", "bytes=99999-").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(416, unsat.statusCode());

            // ETag If-None-Match (quoted and unquoted) -> 304
            var notModified = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("If-None-Match", etag).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(304, notModified.statusCode());

            String unquotedEtag = etag.replace("\"", "");
            var notModifiedUnquoted = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("If-None-Match", unquotedEtag).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(304, notModifiedUnquoted.statusCode());

            // Authorized DELETE -> 204
            var delete = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1"))
                    .header("Authorization", "Bearer secret-token")
                    .DELETE().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(204, delete.statusCode());

            // Subsequent GET -> 404
            var missing = client.send(HttpRequest.newBuilder(URI.create(base + "/media/ad1")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());
        }
    }

    @Test
    void disablesPutAndDeleteWhenAdminTokenIsEmpty() throws Exception {
        ServerMediaStore store = new ServerMediaStore(tempDir, 1024, 4096);
        try (MediaHttpServer server = new MediaHttpServer(store, 0, "")) {
            server.start();
            HttpClient client = HttpClient.newHttpClient();
            var res = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.boundPort() + "/media/ad1"))
                    .header("Authorization", "Bearer anything")
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(sampleMp4(10))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, res.statusCode());
        }
    }
}

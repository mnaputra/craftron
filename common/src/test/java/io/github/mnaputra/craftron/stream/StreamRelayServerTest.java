package io.github.mnaputra.craftron.stream;

import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.AudioChunk;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Hello;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;
import io.github.mnaputra.craftron.browser.stream.StreamRelayClient;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamRelayServerTest {

    @Test
    void relaysFramesFromHostToViewerAndRejectsInvalidTokens() throws Exception {
        try (StreamRelayServer server = new StreamRelayServer(0, 4)) {
            server.start();
            int port = server.boundPort();
            String screen = "minecraft:overworld@0,64,0";
            assertTrue(server.registerSession(screen, 1, "secret-token"));

            CompletableFuture<Void> hostConnected = new CompletableFuture<>();
            CompletableFuture<DecoderConfig> viewerConfig = new CompletableFuture<>();
            CompletableFuture<VideoChunk> viewerVideo = new CompletableFuture<>();
            CompletableFuture<AudioChunk> viewerAudio = new CompletableFuture<>();
            CompletableFuture<String> badViewerRejected = new CompletableFuture<>();

            try (StreamRelayClient host = new StreamRelayClient(
                    "127.0.0.1", port,
                    new Hello(StreamFrameCodec.ROLE_HOST_INGEST, screen, 1, "secret-token", 1280, 720, 30),
                    new StreamRelayClient.Listener() {
                        @Override
                        public void onConnected() {
                            hostConnected.complete(null);
                        }

                        @Override
                        public void onFrame(Frame frame) {}

                        @Override
                        public void onDisconnected(String reason, boolean connectFailed) {}
                    });
                 StreamRelayClient badViewer = new StreamRelayClient(
                         "127.0.0.1", port,
                         new Hello(StreamFrameCodec.ROLE_VIEWER_SUB, screen, 1, "wrong-token", 1280, 720, 30),
                         new StreamRelayClient.Listener() {
                             @Override
                             public void onConnected() {}

                             @Override
                             public void onFrame(Frame frame) {}

                             @Override
                             public void onDisconnected(String reason, boolean connectFailed) {
                                 badViewerRejected.complete(reason);
                             }
                         })) {

                hostConnected.get(5, TimeUnit.SECONDS);
                String rejection = badViewerRejected.get(5, TimeUnit.SECONDS);
                assertTrue(rejection.contains("Unauthorized"));

                host.send(new DecoderConfig("{\"codec\":\"vp8\"}"));
                host.send(new VideoChunk(1, 1, 1000L, true, 0, 1280, 720, new byte[]{10, 20, 30}));

                // Late-joining viewer receives cached DecoderConfig + keyframe from ring buffer, then live audio
                try (StreamRelayClient viewer = new StreamRelayClient(
                        "127.0.0.1", port,
                        new Hello(StreamFrameCodec.ROLE_VIEWER_SUB, screen, 1, "secret-token", 1280, 720, 30),
                        new StreamRelayClient.Listener() {
                            @Override
                            public void onConnected() {}

                            @Override
                            public void onFrame(Frame frame) {
                                if (frame instanceof DecoderConfig c) viewerConfig.complete(c);
                                else if (frame instanceof VideoChunk v) viewerVideo.complete(v);
                                else if (frame instanceof AudioChunk a) viewerAudio.complete(a);
                            }

                            @Override
                            public void onDisconnected(String reason, boolean connectFailed) {}
                        })) {
                    assertEquals("{\"codec\":\"vp8\"}", viewerConfig.get(5, TimeUnit.SECONDS).configJson());
                    VideoChunk receivedVideo = viewerVideo.get(5, TimeUnit.SECONDS);
                    assertArrayEquals(new byte[]{10, 20, 30}, receivedVideo.data());

                    host.send(new AudioChunk(1, 2000L, 48000, 2, new byte[]{42, 43}));
                    AudioChunk receivedAudio = viewerAudio.get(5, TimeUnit.SECONDS);
                    assertArrayEquals(new byte[]{42, 43}, receivedAudio.data());
                }
            }
        }
    }

    @Test
    void reRegisteringSameEpochKeepsConnectionsAliveForQualityStepDown() throws Exception {
        try (StreamRelayServer server = new StreamRelayServer(0, 4)) {
            server.start();
            int port = server.boundPort();
            String screen = "minecraft:overworld@-2,-60,1";
            assertTrue(server.registerSession(screen, 1, "secret-token"));

            CompletableFuture<Void> hostConnected = new CompletableFuture<>();
            CompletableFuture<Void> viewerConnected = new CompletableFuture<>();
            CompletableFuture<String> hostDisconnected = new CompletableFuture<>();
            CompletableFuture<String> viewerDisconnected = new CompletableFuture<>();
            CompletableFuture<DecoderConfig> initialConfig = new CompletableFuture<>();
            CompletableFuture<VideoChunk> initialVideo = new CompletableFuture<>();
            CompletableFuture<DecoderConfig> stepDownConfig = new CompletableFuture<>();
            CompletableFuture<VideoChunk> stepDownVideo = new CompletableFuture<>();

            try (StreamRelayClient host = new StreamRelayClient(
                    "127.0.0.1", port,
                    new Hello(StreamFrameCodec.ROLE_HOST_INGEST, screen, 1, "secret-token", 1280, 720, 30),
                    new StreamRelayClient.Listener() {
                        @Override
                        public void onConnected() {
                            hostConnected.complete(null);
                        }

                        @Override
                        public void onFrame(Frame frame) {}

                        @Override
                        public void onDisconnected(String reason, boolean connectFailed) {
                            hostDisconnected.complete(reason);
                        }
                    });
                 StreamRelayClient viewer = new StreamRelayClient(
                         "127.0.0.1", port,
                         new Hello(StreamFrameCodec.ROLE_VIEWER_SUB, screen, 1, "secret-token", 1280, 720, 30),
                         new StreamRelayClient.Listener() {
                             @Override
                             public void onConnected() {
                                 viewerConnected.complete(null);
                             }

                             @Override
                             public void onFrame(Frame frame) {
                                 if (frame instanceof DecoderConfig c) {
                                     if (c.configJson().contains("1280")) {
                                         initialConfig.complete(c);
                                     } else if (c.configJson().contains("854")) {
                                         stepDownConfig.complete(c);
                                     }
                                 } else if (frame instanceof VideoChunk v) {
                                     if (v.width() == 1280) {
                                         initialVideo.complete(v);
                                     } else if (v.width() == 854) {
                                         stepDownVideo.complete(v);
                                     }
                                 }
                             }

                             @Override
                             public void onDisconnected(String reason, boolean connectFailed) {
                                 viewerDisconnected.complete(reason);
                             }
                         })) {

                hostConnected.get(5, TimeUnit.SECONDS);
                viewerConnected.get(5, TimeUnit.SECONDS);

                // Initial 720p30 frames flow normally
                host.send(new DecoderConfig("{\"codec\":\"vp8\",\"codedWidth\":1280,\"codedHeight\":720}"));
                host.send(new VideoChunk(1, 1, 1000L, true, 0, 1280, 720, new byte[]{1, 2, 3}));
                assertEquals("{\"codec\":\"vp8\",\"codedWidth\":1280,\"codedHeight\":720}",
                        initialConfig.get(5, TimeUnit.SECONDS).configJson());
                assertArrayEquals(new byte[]{1, 2, 3}, initialVideo.get(5, TimeUnit.SECONDS).data());

                // Simulate HOST_STEP_DOWN re-registering the same (screen, epoch, token)
                assertTrue(server.registerSession(screen, 1, "secret-token"));
                assertFalse(hostDisconnected.isDone());
                assertFalse(viewerDisconnected.isDone());

                // Same host and viewer sockets must keep relaying the new 480p30 config + keyframe
                host.send(new DecoderConfig("{\"codec\":\"vp8\",\"codedWidth\":854,\"codedHeight\":480}"));
                host.send(new VideoChunk(2, 2, 2000L, true, 0, 854, 480, new byte[]{4, 5, 6}));
                assertEquals("{\"codec\":\"vp8\",\"codedWidth\":854,\"codedHeight\":480}",
                        stepDownConfig.get(5, TimeUnit.SECONDS).configJson());
                assertArrayEquals(new byte[]{4, 5, 6}, stepDownVideo.get(5, TimeUnit.SECONDS).data());
                assertFalse(hostDisconnected.isDone());
                assertFalse(viewerDisconnected.isDone());

                // A genuine epoch change / failover must still disconnect stale sockets
                assertTrue(server.registerSession(screen, 2, "new-token"));
                assertTrue(hostDisconnected.get(5, TimeUnit.SECONDS).contains("New host epoch"));
                assertTrue(viewerDisconnected.get(5, TimeUnit.SECONDS).contains("New host epoch"));
            }
        }
    }
}

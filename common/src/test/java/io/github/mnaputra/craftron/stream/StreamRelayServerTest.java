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
}

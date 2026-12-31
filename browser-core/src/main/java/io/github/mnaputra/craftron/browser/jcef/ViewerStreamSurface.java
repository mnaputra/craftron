package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.PageState;
import io.github.mnaputra.craftron.browser.stream.KeyframeGate;
import io.github.mnaputra.craftron.browser.stream.LocalStreamBridge;
import io.github.mnaputra.craftron.browser.stream.RemoteInputSink;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.AudioChunk;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Hello;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.NeedKeyframe;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.StreamStats;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;
import io.github.mnaputra.craftron.browser.stream.StreamI420;
import io.github.mnaputra.craftron.browser.stream.StreamRelayClient;
import org.cef.browser.CraftronOsrBrowser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * Mode B viewer {@link BrowserSurface} backed by a lightweight hidden {@code viewer.html} WebCodecs VP8+Opus worker
 * served from {@link LocalStreamBridge}.
 * <p>
 * Decoded {@code I420} pictures are pulled over loopback WebSocket (NO {@code onPaint}, keeping Chromium memory low)
 * and written into {@link BrowserFrameBuffer}, so curved M5 screens, LED grids, brightness LUTs, and directional stereo
 * spatial audio work identically to Mode A. All pointer/keyboard interactions are forwarded via {@link RemoteInputSink}.
 */
final class ViewerStreamSurface implements BrowserSurface {
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron-ViewerStream");
    private static final AtomicInteger NEXT_ID = new AtomicInteger();
    private static final long KEYFRAME_REQUEST_INTERVAL_NANOS = 1_500_000_000L;
    private static final float AUDIO_EPSILON = 0.005f;

    private final BrowserFrameBuffer frameBuffer;
    private final LocalStreamBridge bridge;
    private final String wsRoute;
    private final CraftronOsrBrowser decoderBrowser;
    private final Runnable closeDecoderBrowser;
    private final StreamRelayClient relayClient;
    private final RemoteInputSink inputSink;
    private final int hostEpoch;
    private final KeyframeGate keyframeGate = new KeyframeGate();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile LocalStreamBridge.WsConnection decoderSocket;
    private volatile String pendingDecoderConfig;
    private volatile String currentUrl = "";
    private volatile boolean corsAudioBlocked;
    private volatile int streamBitrateKbps;
    private volatile int streamFps;
    private volatile long lastKeyframeReqNanos = System.nanoTime() - KEYFRAME_REQUEST_INTERVAL_NANOS;
    private volatile long lastKeyframeRxNanos;
    private volatile boolean loggedFirstFrame;
    private volatile boolean loggedFirstAudio;

    private int[] bgraIntScratch;
    private ByteBuffer wsSendScratch = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
    private float sentGain = -1f;
    private float sentPan = 0f;

    ViewerStreamSurface(
            LocalStreamBridge bridge,
            JcefBrowserEngine engine,
            String relayHost,
            int relayPort,
            String screenKey,
            int hostEpoch,
            String authToken,
            int initialWidth,
            int initialHeight,
            RemoteInputSink inputSink,
            BiConsumer<String, Boolean> onStreamEnded
    ) {
        this.bridge = bridge;
        this.hostEpoch = hostEpoch;
        this.inputSink = inputSink;
        this.frameBuffer = new BrowserFrameBuffer(initialWidth, initialHeight);
        this.bgraIntScratch = new int[initialWidth * initialHeight];
        this.wsRoute = "dec-" + NEXT_ID.incrementAndGet();

        bridge.registerWs(wsRoute, new LocalStreamBridge.WsHandler() {
            @Override
            public void onOpen(LocalStreamBridge.WsConnection connection) {
                LOGGER.info("Mode B viewer decoder worker connected ({})", wsRoute);
                keyframeGate.reset();
                String cfg = pendingDecoderConfig;
                if (cfg != null) {
                    sendDecoderText(connection, "{\"decoder\":" + cfg + "}");
                }
                if (sentGain >= 0f) {
                    sendSpatialJson(connection, sentGain, sentPan);
                }
                decoderSocket = connection;
                if (relayClient != null && relayClient.isConnected()) {
                    requestKeyframeNow();
                }
            }

            @Override
            public void onMessage(int opcode, byte[] data) {
                onMessage(opcode, data, data.length);
            }

            @Override
            public void onMessage(int opcode, byte[] data, int length) {
                if (opcode == LocalStreamBridge.OPCODE_BINARY) {
                    onDecodedI420(data, length);
                } else if (opcode == LocalStreamBridge.OPCODE_TEXT) {
                    String text = new String(data, 0, length, StandardCharsets.UTF_8);
                    if (text.contains("\"needKey\"")) {
                        requestKeyframeNow();
                    } else if (text.contains("\"error\"")) {
                        LOGGER.warn("Mode B viewer decoder error: {}", text);
                    } else if (text.contains("\"diag\"") || text.contains("\"ready\"")) {
                        LOGGER.info("Mode B viewer decoder diag: {}", text);
                    }
                }
            }

            @Override
            public void onClose() {
                decoderSocket = null;
            }
        });

        String viewerUrl = bridge.url("viewer") + "?socket=" + wsRoute + "&delay=180";
        this.decoderBrowser = engine.openInternalWorker(viewerUrl);
        this.closeDecoderBrowser = () -> engine.closeInternalWorker(decoderBrowser);

        Hello hello = new Hello(StreamFrameCodec.ROLE_VIEWER_SUB, screenKey, hostEpoch, authToken, initialWidth, initialHeight, 30);
        this.relayClient = new StreamRelayClient(relayHost, relayPort, hello, new StreamRelayClient.Listener() {
            @Override
            public void onConnected() {
                LOGGER.info("Mode B viewer connected to relay {}:{} (epoch {})", relayHost, relayPort, hostEpoch);
                keyframeGate.reset();
                if (decoderSocket != null) {
                    requestKeyframeNow();
                }
            }

            @Override
            public void onFrame(Frame frame) {
                handleRelayFrame(frame);
            }

            @Override
            public void onDisconnected(String reason, boolean connectFailed) {
                LOGGER.info("Mode B viewer disconnected from relay {}:{} (connectFailed={}): {}",
                        relayHost, relayPort, connectFailed, reason);
                if (!closed.get() && onStreamEnded != null) {
                    onStreamEnded.accept(reason, connectFailed);
                }
            }
        });
    }

    private void handleRelayFrame(Frame frame) {
        if (closed.get()) {
            return;
        }
        switch (frame) {
            case DecoderConfig cfg -> {
                boolean changed = !cfg.configJson().equals(pendingDecoderConfig);
                pendingDecoderConfig = cfg.configJson();
                LocalStreamBridge.WsConnection ws = decoderSocket;
                if (ws != null && changed) {
                    keyframeGate.reset();
                    sendDecoderText(ws, "{\"decoder\":" + cfg.configJson() + "}");
                }
            }
            case VideoChunk v -> {
                // Never advance keyframeGate while viewer.html's WebSocket or DecoderConfig is not ready yet;
                // otherwise keyframe #1 is swallowed and the first chunk sent to VideoDecoder is a delta -> DataError.
                LocalStreamBridge.WsConnection ws = decoderSocket;
                if (ws == null || pendingDecoderConfig == null) {
                    return;
                }
                if (keyframeGate.accept(v.keyframe(), v.temporalLayer(), v.baseIndex())) {
                    if (v.keyframe()) {
                        lastKeyframeRxNanos = System.nanoTime();
                    }
                    ByteBuffer payload = ensureSendScratch(16 + v.data().length)
                            .put((byte) 1)
                            .put((byte) (v.keyframe() ? 1 : 0))
                            .putShort((short) 0)
                            .putInt(v.sequence())
                            .putDouble(v.ptsUs())
                            .put(v.data())
                            .flip();
                    try {
                        ws.sendBinary(payload);
                    } catch (IOException ignored) {
                        // Worker closed
                    }
                } else {
                    requestKeyframeNow();
                }
            }
            case AudioChunk a -> {
                LocalStreamBridge.WsConnection ws = decoderSocket;
                if (ws != null) {
                    if (!loggedFirstAudio) {
                        loggedFirstAudio = true;
                        LOGGER.info("Mode B viewer received first Opus audio packet ({} bytes, {} Hz, {} ch)",
                                a.data().length, a.sampleRate(), a.channels());
                    }
                    ByteBuffer payload = ensureSendScratch(16 + a.data().length)
                            .put((byte) 2)
                            .put((byte) 1)
                            .putShort((short) 0)
                            .putInt(a.sequence())
                            .putDouble(a.ptsUs())
                            .put(a.data())
                            .flip();
                    try {
                        ws.sendBinary(payload);
                    } catch (IOException ignored) {
                        // Worker closed
                    }
                }
            }
            case StreamStats s -> {
                streamBitrateKbps = s.bitrateKbps();
                streamFps = s.fps();
                corsAudioBlocked = s.corsAudioBlocked();
            }
            default -> {}
        }
    }

    private ByteBuffer ensureSendScratch(int needed) {
        if (wsSendScratch.capacity() < needed) {
            int grown = Math.max(needed, wsSendScratch.capacity() * 2);
            wsSendScratch = ByteBuffer.allocate(grown).order(ByteOrder.LITTLE_ENDIAN);
        }
        wsSendScratch.clear();
        return wsSendScratch;
    }

    private void requestKeyframeNow() {
        long now = System.nanoTime();
        if (lastKeyframeRxNanos > 0 && now - lastKeyframeRxNanos < KEYFRAME_REQUEST_INTERVAL_NANOS) {
            return;
        }
        if (now - lastKeyframeReqNanos >= KEYFRAME_REQUEST_INTERVAL_NANOS) {
            lastKeyframeReqNanos = now;
            relayClient.send(new NeedKeyframe(hostEpoch));
        }
    }

    private synchronized void onDecodedI420(byte[] data, int length) {
        if (closed.get() || length < 12) {
            return;
        }
        ByteBuffer header = ByteBuffer.wrap(data, 0, 12).order(ByteOrder.LITTLE_ENDIAN);
        int width = header.getInt(4);
        int height = header.getInt(8);
        if (width <= 0 || height <= 0 || length < 12 + StreamI420.byteCount(width, height)) {
            return;
        }
        int neededPixels = width * height;
        if (bgraIntScratch == null || bgraIntScratch.length < neededPixels) {
            bgraIntScratch = new int[neededPixels];
        }
        StreamI420.toBgraInts(data, 12, width, height, bgraIntScratch);
        frameBuffer.updateFromBgraInts(bgraIntScratch, width, height);
        if (!loggedFirstFrame) {
            loggedFirstFrame = true;
            LOGGER.info("Mode B viewer displayed first decoded frame ({}x{}, epoch {})", width, height, hostEpoch);
        }
    }

    private static void sendDecoderText(LocalStreamBridge.WsConnection ws, String text) {
        try {
            ws.sendText(text);
        } catch (IOException ignored) {
            // Worker closed
        }
    }

    private static void sendSpatialJson(LocalStreamBridge.WsConnection ws, float gain, float pan) {
        sendDecoderText(ws, String.format(Locale.ROOT, "{\"spatial\":true,\"gain\":%.3f,\"pan\":%.3f}", gain, pan));
    }

    public boolean isCorsAudioBlocked() {
        return corsAudioBlocked;
    }

    public int streamBitrateKbps() {
        return streamBitrateKbps;
    }

    public int streamFps() {
        return streamFps;
    }

    // --- BrowserSurface implementation -------------------------------------------------------------------------------

    @Override
    public void loadUrl(String url) {
        this.currentUrl = url;
    }

    @Override
    public void reload() {}

    @Override
    public void goBack() {
        if (!closed.get() && inputSink != null) {
            inputSink.onNavigateHistory(false);
        }
    }

    @Override
    public void goForward() {
        if (!closed.get() && inputSink != null) {
            inputSink.onNavigateHistory(true);
        }
    }

    @Override
    public void resize(int width, int height) {}

    @Override
    public void setPaused(boolean paused) {}

    @Override
    public void setMediaPaused(boolean paused) {
        if (paused) {
            setAudioSpatial(0f, sentPan);
        }
    }

    @Override
    public void setFrameRate(int fps) {}

    @Override
    public void setColorAdjust(float brightness, float contrast) {
        frameBuffer.setColorAdjust(brightness, contrast);
    }

    @Override
    public void setAudioSpatial(float gain, float pan) {
        if (closed.get()) {
            return;
        }
        float clampedGain = Float.isNaN(gain) ? 0f : Math.max(0f, Math.min(1f, gain));
        float clampedPan = Float.isNaN(pan) ? 0f : Math.max(-1f, Math.min(1f, pan));
        if (Math.abs(clampedGain - sentGain) <= AUDIO_EPSILON && Math.abs(clampedPan - sentPan) <= AUDIO_EPSILON) {
            return;
        }
        sentGain = clampedGain;
        sentPan = clampedPan;
        LocalStreamBridge.WsConnection ws = decoderSocket;
        if (ws != null) {
            sendSpatialJson(ws, clampedGain, clampedPan);
        }
    }

    @Override
    public void sendMouseMove(int x, int y) {
        if (!closed.get() && inputSink != null) {
            inputSink.onMouseMove(x, y);
        }
    }

    @Override
    public void sendMouseButton(int x, int y, int button, boolean down, int clickCount) {
        if (!closed.get() && inputSink != null) {
            inputSink.onMouseButton(x, y, button, down, clickCount);
        }
    }

    @Override
    public void sendMouseWheel(int x, int y, double deltaY) {
        if (!closed.get() && inputSink != null) {
            inputSink.onMouseWheel(x, y, deltaY);
        }
    }

    @Override
    public void sendCharTyped(char character) {
        if (!closed.get() && inputSink != null) {
            inputSink.onCharTyped(character);
        }
    }

    @Override
    public void sendKeyEvent(int awtKeyCode, int awtModifiers, boolean down) {
        if (!closed.get() && inputSink != null) {
            inputSink.onKeyEvent(awtKeyCode, awtModifiers, down);
        }
    }

    @Override
    public boolean canGoBack() {
        return true;
    }

    @Override
    public boolean canGoForward() {
        return true;
    }

    @Override
    public BrowserFrameBuffer frameBuffer() {
        return frameBuffer;
    }

    @Override
    public String currentUrl() {
        return currentUrl;
    }

    @Override
    public PageState pageState() {
        return new PageState(currentUrl, null, 0, 0);
    }

    @Override
    public void observePage() {}

    @Override
    public void applyMedia(boolean playing, double timeSeconds, double rate) {}

    @Override
    public void scrollTo(int x, int y) {}

    @Override
    public boolean isLoading() {
        return frameBuffer.generation() == 0L;
    }

    @Override
    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            relayClient.close();
            bridge.unregisterWs(wsRoute);
            LocalStreamBridge.WsConnection ws = decoderSocket;
            decoderSocket = null;
            if (ws != null) {
                ws.close();
            }
            closeDecoderBrowser.run();
        }
    }
}

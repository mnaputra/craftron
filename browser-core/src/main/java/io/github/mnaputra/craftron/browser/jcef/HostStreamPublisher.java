package io.github.mnaputra.craftron.browser.jcef;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.mnaputra.craftron.browser.stream.HostStreamHandle;
import io.github.mnaputra.craftron.browser.stream.LocalStreamBridge;
import io.github.mnaputra.craftron.browser.stream.StreamAudioTapScript;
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
import org.cef.browser.CefPaintEvent;
import org.cef.browser.CraftronOsrBrowser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Rectangle;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Publishes an isolated host {@link JcefBrowserSurface} to the server's {@code StreamRelayServer}.
 * <p>
 * Converts dirty-rect {@code onPaint} BGRA frames to {@code I420}, pushes them over {@link LocalStreamBridge} WebSocket
 * to a hidden Chromium WebCodecs {@code encoder.html} page (VP8 {@code L1T2}), and taps page audio via
 * {@link StreamAudioTapScript} ({@code craftronQuery} Opus 48 kHz) on the same host epoch clock.
 */
final class HostStreamPublisher implements HostStreamHandle {
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron-HostStream");
    private static final AtomicInteger NEXT_ID = new AtomicInteger();
    private static final int WS_HEADER = 32;
    private static final int MAX_IN_FLIGHT = 2;
    private static final long KEYFRAME_MIN_INTERVAL_NANOS = 1_500_000_000L;
    private static final long PRESSURE_COOLDOWN_NANOS = 10_000_000_000L;

    private final JcefBrowserSurface hostSurface;
    private final LocalStreamBridge bridge;
    private final String wsRoute;
    private final CraftronOsrBrowser encoderBrowser;
    private final Runnable closeEncoderBrowser;
    private final StreamRelayClient relayClient;
    private final long epochNanos = System.nanoTime();
    private final Consumer<CefPaintEvent> paintListener;
    private final Consumer<String> audioListener;
    private final Thread audioInjector;

    private final Object frameLock = new Object();
    private volatile int streamWidth;
    private volatile int streamHeight;
    private volatile int streamFps;
    private volatile int streamBitrateKbps;
    private StreamI420 i420;
    private ByteBuffer sendBuf;
    private long latestPtsUs;
    private long lastPaintConvertNanos;
    private long lastKeyframeEmitNanos;
    private boolean fresh;
    private int inFlight;
    private boolean firstFrame = true;
    private volatile boolean keyframeWanted = true;
    private volatile boolean closed;
    private volatile LocalStreamBridge.WsConnection encoderSocket;
    private volatile boolean encoderReady;
    private volatile String lastDecoderConfig;
    private volatile boolean loggedFirstKeyframe;
    private volatile boolean corsAudioBlocked;
    private volatile int measuredBitrateKbps;
    private final AtomicLong encodedBytesWindow = new AtomicLong();
    private volatile long lastStatsNanos = System.nanoTime();
    private volatile Runnable pressureListener;
    private int pressureStreak;
    private long lastPressureNotifyNanos;

    private int videoSeq;
    private int baseIndex;
    private int audioSeq;
    private double audioClockOffsetMs = Double.NaN;

    HostStreamPublisher(
            JcefBrowserSurface hostSurface,
            LocalStreamBridge bridge,
            JcefBrowserEngine engine,
            String relayHost,
            int relayPort,
            String screenKey,
            int hostEpoch,
            String authToken,
            int width,
            int height,
            int fps,
            int bitrateKbps,
            Consumer<String> onDisconnected
    ) {
        this.hostSurface = hostSurface;
        this.bridge = bridge;
        this.streamWidth = width;
        this.streamHeight = height;
        this.streamFps = fps;
        this.streamBitrateKbps = bitrateKbps;
        this.i420 = new StreamI420(width, height);
        this.sendBuf = ByteBuffer.allocateDirect(WS_HEADER + StreamI420.byteCount(width, height))
                .order(ByteOrder.LITTLE_ENDIAN);
        this.wsRoute = "enc-" + NEXT_ID.incrementAndGet();

        bridge.registerWs(wsRoute, new LocalStreamBridge.WsHandler() {
            @Override
            public void onOpen(LocalStreamBridge.WsConnection connection) {
                encoderSocket = connection;
                LOGGER.info("Mode B host encoder worker connected ({})", wsRoute);
                synchronized (frameLock) {
                    keyframeWanted = true;
                    frameLock.notifyAll();
                }
            }

            @Override
            public void onMessage(int opcode, byte[] data) {
                onMessage(opcode, data, data.length);
            }

            @Override
            public void onMessage(int opcode, byte[] data, int length) {
                if (opcode == LocalStreamBridge.OPCODE_TEXT) {
                    handleEncoderJson(new String(data, 0, length, StandardCharsets.UTF_8));
                } else if (opcode == LocalStreamBridge.OPCODE_BINARY) {
                    handleEncoderBinary(data, length);
                }
            }

            @Override
            public void onClose() {
                encoderSocket = null;
                encoderReady = false;
            }
        });

        String encoderUrl = bridge.url("encoder") + "?socket=" + wsRoute
                + "&w=" + width + "&h=" + height + "&fps=" + fps + "&bitrate=" + (bitrateKbps * 1000);
        this.encoderBrowser = engine.openInternalWorker(encoderUrl);
        this.closeEncoderBrowser = () -> engine.closeInternalWorker(encoderBrowser);

        Hello hello = new Hello(StreamFrameCodec.ROLE_HOST_INGEST, screenKey, hostEpoch, authToken, width, height, fps);
        this.relayClient = new StreamRelayClient(relayHost, relayPort, hello, new StreamRelayClient.Listener() {
            @Override
            public void onConnected() {
                LOGGER.info("Mode B host connected to relay {}:{} (epoch {})", relayHost, relayPort, hostEpoch);
                String cfg = lastDecoderConfig;
                if (cfg != null) {
                    relayClient.send(new DecoderConfig(cfg));
                }
                requestKeyframe(false);
            }

            @Override
            public void onFrame(Frame frame) {
                if (frame instanceof NeedKeyframe) {
                    String cfg = lastDecoderConfig;
                    if (cfg != null) {
                        relayClient.send(new DecoderConfig(cfg));
                    }
                    requestKeyframe(true);
                }
            }

            @Override
            public void onDisconnected(String reason, boolean connectFailed) {
                LOGGER.info("Mode B host disconnected from relay {}:{} (connectFailed={}): {}",
                        relayHost, relayPort, connectFailed, reason);
                if (!closed && onDisconnected != null) {
                    onDisconnected.accept(reason);
                }
            }
        });

        this.paintListener = this::onHostPaint;
        this.audioListener = this::onHostAudioMessage;
        hostSurface.addPaintListener(paintListener);
        hostSurface.setStreamAudioListener(audioListener);

        Thread.ofPlatform().daemon().name("Craftron-HostPush-" + wsRoute).start(this::pushLoop);
        this.audioInjector = Thread.ofPlatform().daemon().name("Craftron-HostAudioTap-" + wsRoute).start(this::audioInjectLoop);
        hostSurface.browser().requestRepaint();
    }

    private void requestKeyframe(boolean pokePaint) {
        synchronized (frameLock) {
            keyframeWanted = true;
            frameLock.notifyAll();
        }
        if (pokePaint && !loggedFirstKeyframe) {
            hostSurface.browser().requestRepaint();
        }
    }

    private void audioInjectLoop() {
        while (!closed && !hostSurface.isClosed()) {
            try {
                hostSurface.browser().executeJavaScriptInAllFrames(StreamAudioTapScript.INSTALL, "craftron://stream-audio-tap");
                Thread.sleep(audioTapped ? 2500 : 750);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable ignored) {
                // Best effort during teardown
            }
        }
    }

    private volatile boolean loggedFirstPaint;
    private volatile boolean loggedFirstPush;
    private volatile boolean loggedFirstAck;
    private volatile boolean audioTapped;

    private void onHostPaint(CefPaintEvent event) {
        if (closed || event.getPopup()) {
            return;
        }
        try {
            int w = event.getWidth();
            int h = event.getHeight();
            ByteBuffer bgra = event.getRenderedFrame();
            if (w <= 0 || h <= 0 || bgra == null) {
                return;
            }
            int targetW = streamWidth;
            int targetH = streamHeight;
            int targetFps = Math.max(1, streamFps);
            if (!loggedFirstPaint) {
                loggedFirstPaint = true;
                LOGGER.info("Mode B host received first paint ({}x{}, target {}x{})", w, h, targetW, targetH);
            }
            long nowNanos = System.nanoTime();
            long minIntervalNanos = 850_000_000L / targetFps;
            long ptsUs = (nowNanos - epochNanos) / 1000L;
            Rectangle[] dirty = event.getDirtyRects();
            synchronized (frameLock) {
                int maxInFlight = (targetW * targetH >= 1920 * 1080) ? 1 : MAX_IN_FLIGHT;
                // Avoid burning CPU converting extra paints while encoder is saturated or faster than stream FPS
                if (!firstFrame && fresh && (inFlight >= maxInFlight || (nowNanos - lastPaintConvertNanos < minIntervalNanos))) {
                    return;
                }
                if (i420.width() != targetW || i420.height() != targetH) {
                    i420 = new StreamI420(targetW, targetH);
                    sendBuf = ByteBuffer.allocateDirect(WS_HEADER + StreamI420.byteCount(targetW, targetH))
                            .order(ByteOrder.LITTLE_ENDIAN);
                    firstFrame = true;
                }
                if (w == targetW && h == targetH) {
                    i420.updateFromBgra(bgra, firstFrame ? null : dirty);
                } else {
                    i420.updateFromBgraScaled(bgra, w, h);
                }
                lastPaintConvertNanos = nowNanos;
                firstFrame = false;
                latestPtsUs = ptsUs;
                fresh = true;
                frameLock.notifyAll();
            }
        } catch (Throwable t) {
            LOGGER.error("Mode B host onHostPaint error", t);
        }
    }

    private void pushLoop() {
        long lastRepaintPokeNanos = 0L;
        try {
            while (!closed) {
                LocalStreamBridge.WsConnection ws = encoderSocket;
                synchronized (frameLock) {
                    while (!closed && (ws == null || !encoderReady || !fresh
                            || inFlight >= ((streamWidth * streamHeight >= 1920 * 1080) ? 1 : MAX_IN_FLIGHT))) {
                        if (encoderReady && !fresh && !loggedFirstKeyframe) {
                            long nowNanos = System.nanoTime();
                            if (nowNanos - lastRepaintPokeNanos >= 500_000_000L) {
                                lastRepaintPokeNanos = nowNanos;
                                hostSurface.browser().requestRepaint();
                            }
                        }
                        try {
                            frameLock.wait(250);
                        } catch (InterruptedException e) {
                            return;
                        }
                        ws = encoderSocket;
                    }
                    if (closed) {
                        return;
                    }
                    long nowNanos = System.nanoTime();
                    boolean emitKeyframe = keyframeWanted
                            && (!loggedFirstKeyframe || lastKeyframeEmitNanos == 0L
                                || nowNanos - lastKeyframeEmitNanos >= KEYFRAME_MIN_INTERVAL_NANOS);
                    fresh = false;
                    inFlight++;
                    sendBuf.clear();
                    sendBuf.putInt(0, inFlight);
                    sendBuf.putInt(4, emitKeyframe ? 1 : 0);
                    sendBuf.putDouble(8, latestPtsUs);
                    sendBuf.position(WS_HEADER);
                    i420.writeTo(sendBuf);
                    sendBuf.flip();
                    if (emitKeyframe) {
                        keyframeWanted = false;
                        lastKeyframeEmitNanos = nowNanos;
                    }
                }
                try {
                    int bytes = sendBuf.remaining();
                    ws.sendBinary(sendBuf);
                    if (!loggedFirstPush) {
                        loggedFirstPush = true;
                        LOGGER.info("Mode B host pushed first I420 frame to encoder ({} bytes)", bytes);
                    }
                } catch (IOException e) {
                    LOGGER.warn("Mode B host failed to push frame to encoder: {}", e.getMessage());
                    synchronized (frameLock) {
                        inFlight = Math.max(0, inFlight - 1);
                    }
                }
            }
        } catch (Throwable t) {
            LOGGER.error("Mode B host pushLoop crashed", t);
        }
    }

    private void handleEncoderJson(String text) {
        try {
            JsonObject obj = JsonParser.parseString(text).getAsJsonObject();
            if (obj.has("ready") && obj.get("ready").getAsBoolean()) {
                encoderReady = true;
                LOGGER.info("Mode B host VP8 encoder ready ({}x{} @ {} fps, {} kbps, cfg={})",
                        streamWidth, streamHeight, streamFps, streamBitrateKbps,
                        obj.has("config") ? obj.get("config") : "default");
                synchronized (frameLock) {
                    keyframeWanted = true;
                    lastKeyframeEmitNanos = 0L;
                    frameLock.notifyAll();
                }
                hostSurface.browser().requestRepaint();
            } else if (obj.has("fallback")) {
                LOGGER.warn("Mode B host encoder switching to fallback level {}: {}",
                        obj.get("fallback").getAsInt(), obj.has("reason") ? obj.get("reason").getAsString() : text);
                synchronized (frameLock) {
                    keyframeWanted = true;
                    lastKeyframeEmitNanos = 0L;
                    firstFrame = true;
                    frameLock.notifyAll();
                }
                hostSurface.browser().requestRepaint();
            } else if (obj.has("perf")) {
                handleEncoderPerf(obj);
            } else if (obj.has("config")) {
                LOGGER.info("Mode B host encoder configured: {}", obj);
            } else if (obj.has("diag")) {
                LOGGER.info("Mode B host encoder diag: {}", text);
            } else if (obj.has("decoder")) {
                String cfg = obj.get("decoder").toString();
                lastDecoderConfig = cfg;
                LOGGER.info("Mode B host encoder emitted DecoderConfig: {}", cfg);
                relayClient.send(new DecoderConfig(cfg));
            } else if (obj.has("error")) {
                LOGGER.warn("Mode B encoder error: {}", obj.get("error").getAsString());
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Malformed encoder JSON: {}", text, e);
        }
    }

    private void handleEncoderPerf(JsonObject obj) {
        int recvDelta = obj.has("recvDelta") ? obj.get("recvDelta").getAsInt() : 0;
        int encodedDelta = obj.has("encodedDelta") ? obj.get("encodedDelta").getAsInt() : 0;
        int droppedDelta = obj.has("droppedDelta") ? obj.get("droppedDelta").getAsInt() : 0;
        int queue = obj.has("queue") ? obj.get("queue").getAsInt() : 0;
        // 2-second window; detect sustained encoder backlog or severe frame drop (ignore occasional 1-2 frame blips)
        int targetWindowFrames = Math.max(1, streamFps * 2);
        int dropThreshold = Math.max(4, targetWindowFrames / 5);
        boolean pressured = droppedDelta >= dropThreshold
                || queue >= 3
                || (recvDelta >= targetWindowFrames * 0.65 && encodedDelta < targetWindowFrames * 0.55);
        if (!pressured) {
            pressureStreak = 0;
            return;
        }
        pressureStreak++;
        long now = System.nanoTime();
        if (pressureStreak >= 3 && now - lastPressureNotifyNanos >= PRESSURE_COOLDOWN_NANOS) {
            pressureStreak = 0;
            lastPressureNotifyNanos = now;
            Runnable listener = this.pressureListener;
            if (listener != null) {
                LOGGER.info("Mode B host encoder under load (recv={}, encoded={}, dropped={}, q={}); requesting step-down",
                        recvDelta, encodedDelta, droppedDelta, queue);
                listener.run();
            }
        }
    }

    private void handleEncoderBinary(byte[] data, int length) {
        if (length < 8) {
            return;
        }
        ByteBuffer buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN);
        byte kind = buf.get(0);
        if (kind == 2) {
            if (!loggedFirstAck) {
                loggedFirstAck = true;
                LOGGER.info("Mode B host received first ack from encoder");
            }
            synchronized (frameLock) {
                inFlight = Math.max(0, inFlight - 1);
                frameLock.notifyAll();
            }
            return;
        }
        if (kind != 1 || length <= 16) {
            return;
        }
        boolean keyframe = buf.get(1) == 1;
        int layer = buf.get(2) & 0xFF;
        long ptsUs = (long) buf.getDouble(8);
        byte[] vp8 = new byte[length - 16];
        System.arraycopy(data, 16, vp8, 0, vp8.length);
        if (layer == 0) {
            baseIndex++;
        }
        if (keyframe && !loggedFirstKeyframe) {
            loggedFirstKeyframe = true;
            LOGGER.info("Mode B host published first VP8 keyframe ({} bytes, {}x{})", vp8.length, streamWidth, streamHeight);
        }
        encodedBytesWindow.addAndGet(vp8.length);
        relayClient.send(new VideoChunk(++videoSeq, baseIndex, ptsUs, keyframe, layer, streamWidth, streamHeight, vp8));
        maybePublishStats();
    }

    private volatile boolean loggedFirstAudio;

    private void onHostAudioMessage(String jsonText) {
        if (closed) {
            return;
        }
        try {
            JsonObject msg = JsonParser.parseString(jsonText).getAsJsonObject();
            if (msg.has("state")) {
                String state = msg.get("state").getAsString();
                corsAudioBlocked = "blocked".equals(state);
                if ("failed".equals(state)) {
                    LOGGER.warn("Mode B host audio tap failed: {}",
                            msg.has("error") ? msg.get("error").getAsString() : jsonText);
                } else if ("none".equals(state)) {
                    LOGGER.debug("Mode B host audio tap state -> none");
                } else {
                    if ("tapped".equals(state)) {
                        audioTapped = true;
                    }
                    LOGGER.info("Mode B host audio tap state -> {}", state);
                }
                return;
            }
            if (!msg.has("packets")) {
                return;
            }
            double localNowMs = (System.nanoTime() - epochNanos) / 1e6;
            double pageNowMs = msg.get("now").getAsDouble();
            double lagMs = msg.get("lag").getAsDouble();
            double sampleOffset = localNowMs - pageNowMs;
            if (Double.isNaN(audioClockOffsetMs) || Math.abs(sampleOffset - audioClockOffsetMs) > 500.0) {
                audioClockOffsetMs = sampleOffset;
            } else {
                audioClockOffsetMs = audioClockOffsetMs * 0.9 + sampleOffset * 0.1;
            }
            int rate = msg.has("rate") ? msg.get("rate").getAsInt() : 48000;
            int channels = msg.has("ch") ? msg.get("ch").getAsInt() : 2;
            for (JsonElement elem : msg.getAsJsonArray("packets")) {
                JsonObject pkt = elem.getAsJsonObject();
                byte[] opus = Base64.getDecoder().decode(pkt.get("d").getAsString());
                double pagePtsMs = pkt.get("t").getAsDouble() / 1000.0 + lagMs;
                long ptsUs = Math.max(0L, (long) ((pagePtsMs + audioClockOffsetMs) * 1000.0));
                if (!loggedFirstAudio) {
                    loggedFirstAudio = true;
                    LOGGER.info("Mode B host published first Opus audio packet ({} bytes, {} Hz, {} ch)",
                            opus.length, rate, channels);
                }
                relayClient.send(new AudioChunk(++audioSeq, ptsUs, rate, channels, opus));
            }
        } catch (RuntimeException ignored) {
            // Ignore malformed untrusted page messages
        }
    }

    private void maybePublishStats() {
        long now = System.nanoTime();
        long elapsedNanos = now - lastStatsNanos;
        if (elapsedNanos >= 2_000_000_000L) {
            lastStatsNanos = now;
            long bytes = encodedBytesWindow.getAndSet(0);
            int kbps = (int) Math.round((bytes * 8.0) / (elapsedNanos / 1e6));
            measuredBitrateKbps = kbps;
            relayClient.send(new StreamStats(kbps, streamFps, 0, corsAudioBlocked));
        }
    }

    @Override
    public boolean isConnected() {
        return !closed && relayClient.isConnected();
    }

    @Override
    public boolean isCorsAudioBlocked() {
        return corsAudioBlocked;
    }

    @Override
    public int currentBitrateKbps() {
        return measuredBitrateKbps > 0 ? measuredBitrateKbps : streamBitrateKbps;
    }

    @Override
    public void setPressureListener(Runnable listener) {
        this.pressureListener = listener;
    }

    @Override
    public void reconfigure(int width, int height, int fps, int bitrateKbps) {
        if (closed) {
            return;
        }
        this.streamWidth = width;
        this.streamHeight = height;
        this.streamFps = fps;
        this.streamBitrateKbps = bitrateKbps;
        synchronized (frameLock) {
            this.fresh = false;
            this.inFlight = 0;
            this.i420 = new StreamI420(width, height);
            this.sendBuf = ByteBuffer.allocateDirect(WS_HEADER + StreamI420.byteCount(width, height))
                    .order(ByteOrder.LITTLE_ENDIAN);
            this.keyframeWanted = true;
            this.lastKeyframeEmitNanos = 0L;
            this.firstFrame = true;
            this.pressureStreak = 0;
            this.lastPressureNotifyNanos = System.nanoTime();
            frameLock.notifyAll();
        }
        LocalStreamBridge.WsConnection ws = encoderSocket;
        if (ws != null) {
            try {
                ws.sendText("{\"reconfigure\":true,\"w\":" + width + ",\"h\":" + height
                        + ",\"fps\":" + fps + ",\"bitrate\":" + (bitrateKbps * 1000) + "}");
            } catch (IOException ignored) {
                // Reconnect / close path will handle it
            }
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        synchronized (frameLock) {
            frameLock.notifyAll();
        }
        audioInjector.interrupt();
        hostSurface.removePaintListener(paintListener);
        hostSurface.setStreamAudioListener(null);
        relayClient.close();
        bridge.unregisterWs(wsRoute);
        closeEncoderBrowser.run();
    }
}

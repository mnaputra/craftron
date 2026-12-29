package io.github.mnaputra.craftron.bench;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.jcef.BenchAccess;
import org.cef.browser.CefPaintEvent;
import org.cef.browser.CraftronOsrBrowser;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** The page that is streamed, with the sound tap in all its frames. */
final class SourcePage implements AutoCloseable {
    private static final String TAP = new String(LoopbackServer.resource("audio-tap.js"), StandardCharsets.UTF_8);
    /** The square in the clip that turns white when it beeps. */
    private static final int FLASH_COLUMN = 14;
    private static final int FLASH_ROW = 7;
    private static final int REMEMBERED_FRAMES = 600;

    private final BenchChromium chromium;
    private final CraftronOsrBrowser browser;
    private final long epochNanos;
    private final Thread injector;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final ClockOffset audioClock = new ClockOffset();
    private final Map<Long, byte[]> thumbnails = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<Long> thumbnailOrder = new ConcurrentLinkedDeque<>();
    private volatile EncoderSession encoder;
    private volatile Consumer<StreamPacket> audioSink;
    private boolean flashing;
    private int audioSequence;

    final AtomicLong paints = new AtomicLong();
    final AtomicLong audioPackets = new AtomicLong();
    final AtomicLong audioBytes = new AtomicLong();
    final ConcurrentLinkedDeque<Long> flashes = new ConcurrentLinkedDeque<>();
    volatile String audioState = "none";
    volatile double audioPeak;
    volatile JsonObject audioFormat;
    volatile String player = "";
    /** How much later the clip itself beeps than it flashes, in milliseconds. */
    volatile int clipShiftMs;

    SourcePage(BenchChromium chromium, String url, int width, int height, int fps, long epochNanos) {
        this.chromium = chromium;
        this.epochNanos = epochNanos;
        BrowserFrameBuffer frameBuffer = new BrowserFrameBuffer(width, height);
        this.browser = chromium.open(url, width, height, fps, frameBuffer, this::onMessage);
        browser.addOnPaintListener(this::onPaint);
        this.injector = Thread.ofPlatform().daemon().name("Bench-Audio-Scripts").start(this::injectScripts);
    }

    CompletableFuture<Void> ready() {
        return ready;
    }

    void attach(EncoderSession session, Consumer<StreamPacket> sink) {
        audioSink = sink;
        encoder = session;
        browser.requestRepaint(); // A page at rest would not send anything
    }

    void detach() {
        encoder = null;
        audioSink = null;
    }

    void run(String script) {
        browser.executeJavaScript(script, "craftron://bench", 0);
    }

    /** @return what the page looked like at that time, or {@code null} if that is long ago */
    byte[] thumbnailAt(long ptsUs) {
        return thumbnails.get(ptsUs);
    }

    /** Like the mod does on every tick, so that new frames and media are found. */
    private void injectScripts() {
        String spatial = BenchAccess.spatialAudio(0.6f, 0.2f);
        try {
            while (true) {
                browser.executeJavaScriptInAllFrames(TAP, "craftron://audio-tap");
                browser.executeJavaScriptInAllFrames(spatial, "craftron://spatial-audio");
                Thread.sleep(500);
            }
        } catch (InterruptedException e) {
            // Closed
        }
    }

    private void onPaint(CefPaintEvent event) {
        if (event.getPopup()) {
            return;
        }
        paints.incrementAndGet();
        EncoderSession session = encoder;
        if (session == null) {
            return;
        }
        long ptsUs = session.onPaint(event.getRenderedFrame(), event.getDirtyRects(), event.getWidth(), event.getHeight());
        byte[] thumbnail = Thumbnail.of(event.getRenderedFrame(), event.getWidth(), event.getHeight());
        thumbnails.put(ptsUs, thumbnail);
        thumbnailOrder.add(ptsUs);
        if (thumbnailOrder.size() > REMEMBERED_FRAMES) {
            thumbnails.remove(thumbnailOrder.poll());
        }
        boolean white = Thumbnail.brightness(thumbnail, FLASH_COLUMN, FLASH_ROW) > 160;
        if (white && !flashing) {
            flashes.add(ptsUs);
        }
        flashing = white;
    }

    private void onMessage(String message) {
        if (message.startsWith("page:shift ")) {
            clipShiftMs = Integer.parseInt(message.substring(11));
        } else if (message.equals("page:ready")) {
            ready.complete(null);
        } else if (message.startsWith("page:error")) {
            ready.completeExceptionally(new IllegalStateException(message));
        } else if (message.startsWith("page:player ")) {
            player = message.substring(12);
        } else if (message.startsWith("audio:")) {
            onAudio(JsonParser.parseString(message.substring(6)).getAsJsonObject());
        }
    }

    private void onAudio(JsonObject message) {
        double now = (System.nanoTime() - epochNanos) / 1e6;
        if (message.has("state")) {
            String state = message.get("state").getAsString();
            if (message.has("rate")) {
                audioFormat = message;
            } else {
                audioState = state.equals("failed") ? message.toString() : state;
            }
            return;
        }
        audioClock.observe(message.get("now").getAsDouble(), now);
        double lag = message.get("lag").getAsDouble();
        audioPeak = message.get("peak").getAsDouble();
        for (JsonElement element : message.getAsJsonArray("packets")) {
            JsonObject packet = element.getAsJsonObject();
            byte[] body = Base64.getDecoder().decode(packet.get("d").getAsString());
            audioPackets.incrementAndGet();
            audioBytes.addAndGet(body.length);
            Consumer<StreamPacket> sink = audioSink;
            if (sink != null) {
                long ptsUs = (long) (audioClock.toLocalMs(packet.get("t").getAsDouble() / 1000 + lag) * 1000);
                sink.accept(new StreamPacket(StreamPacket.Type.AUDIO, ++audioSequence, 0, ptsUs, false, 0, body));
            }
        }
    }

    @Override
    public void close() {
        injector.interrupt();
        chromium.close(browser);
    }
}

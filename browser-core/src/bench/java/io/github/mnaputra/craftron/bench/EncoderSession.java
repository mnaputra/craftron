package io.github.mnaputra.craftron.bench;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cef.browser.CraftronOsrBrowser;

import java.awt.Rectangle;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Sends what a page paints to a hidden encoder page and receives VP8. Only the newest picture waits: if the encoder is
 * behind, older ones are replaced instead of queued.
 */
final class EncoderSession implements AutoCloseable {
    private static final int HEADER = 40;
    /** Pictures on their way to the page. A second one keeps the pipe busy while the first is unpacked. */
    private static final int MAX_IN_FLIGHT = 2;
    private static final AtomicInteger NUMBER = new AtomicInteger();

    enum Push {
        WEBSOCKET_BGRA("WebSocket, BGRA", "websocket", false),
        WEBSOCKET_I420("WebSocket, I420", "websocket", true),
        HTTP_I420("HTTP stream, I420", "http", true),
        SCHEME_I420("CEF scheme handler, I420", "scheme", true),
        DEVTOOLS_I420("DevTools (base64), I420", "devtools", true);

        final String label;
        private final String script;
        private final boolean i420;

        Push(String label, String script, boolean i420) {
            this.label = label;
            this.script = script;
            this.i420 = i420;
        }
    }

    record Settings(int width, int height, int fps, int bitrate, int layers) {
        static Settings p720(int fps) {
            return new Settings(1280, 720, fps, 1_500_000, 1);
        }

        static Settings p480(int fps) {
            return new Settings(854, 480, fps, 800_000, 1);
        }

        Settings withLayers(int count) {
            return new Settings(width, height, fps, bitrate, count);
        }

        @Override
        public String toString() {
            return height + "p" + fps + (layers > 1 ? ", " + layers + " layers" : "");
        }
    }

    private final BenchChromium chromium;
    private final Settings settings;
    private final Push push;
    private final long epochNanos;
    private final Consumer<StreamPacket> sink;
    private final CraftronOsrBrowser page;
    private final FrameTransport.Scheme scheme;
    private final CompletableFuture<JsonObject> ready = new CompletableFuture<>();
    private final CompletableFuture<LoopbackServer.Connection> frameStream = new CompletableFuture<>();
    private final Thread sender;

    private final Object lock = new Object();
    private final I420Frame i420;
    private ByteBuffer filling;
    private ByteBuffer sending;
    private long latestPtsUs;
    private boolean fresh;
    private int inFlight;
    private boolean closed;

    private volatile LoopbackServer.Connection socket;
    private volatile boolean keyframeWanted;
    private volatile String error;
    private int sequence;
    private int baseIndex;

    final AtomicLong replaced = new AtomicLong();
    final AtomicLong encodedFrames = new AtomicLong();
    final AtomicLong encodedBytes = new AtomicLong();
    final Samples prepareMs = new Samples();
    final Samples encodeLatencyMs = new Samples();
    volatile int maxEncoderQueue;

    /**
     * @param epochNanos {@link System#nanoTime()} at timestamp 0 of the stream
     * @param sink       receives {@code CONFIG} and {@code VIDEO} packets
     */
    EncoderSession(BenchChromium chromium, LoopbackServer server, Settings settings, Push push, boolean probe,
                   long epochNanos, Consumer<StreamPacket> sink) throws Exception {
        this.chromium = chromium;
        this.settings = settings;
        this.push = push;
        this.epochNanos = epochNanos;
        this.sink = sink;
        int bytes = push.i420
                ? I420Frame.byteCount(settings.width, settings.height)
                : settings.width * settings.height * 4;
        this.i420 = push.i420 ? new I420Frame(settings.width, settings.height) : null;
        this.filling = ByteBuffer.allocateDirect(HEADER + bytes).order(ByteOrder.LITTLE_ENDIAN);
        this.sending = ByteBuffer.allocateDirect(HEADER + bytes).order(ByteOrder.LITTLE_ENDIAN);

        String name = "encoder-" + NUMBER.incrementAndGet();
        server.route("encoder", request -> LoopbackServer.Response.ok("text/html", LoopbackServer.resource("encoder.html")));
        server.socket(name, new PageSocket());
        String frames = "";
        if (push == Push.HTTP_I420) {
            frames = server.url("127.0.0.1", name + "-frames");
            server.stream(name + "-frames", new LoopbackServer.SocketHandler() {
                @Override
                public void onOpen(LoopbackServer.Connection connection) {
                    frameStream.complete(connection);
                }

                @Override
                public void onMessage(WebSocketFrames.Message message) {
                    // Only WebSockets receive messages
                }
            });
        }
        this.scheme = push == Push.SCHEME_I420 ? new FrameTransport.Scheme() : null;
        if (scheme != null) {
            frames = "https://" + FrameTransport.Scheme.DOMAIN + "/frame";
            chromium.app().registerSchemeHandlerFactory("https", FrameTransport.Scheme.DOMAIN, scheme);
        }
        this.page = chromium.openHidden(server.url("127.0.0.1", "encoder") + "?socket=" + name + "&push=" + push.script
                + "&w=" + settings.width + "&h=" + settings.height + "&fps=" + settings.fps + "&bitrate=" + settings.bitrate
                + "&layers=" + settings.layers + "&bytes=" + bytes + "&frames=" + frames + (probe ? "&probe" : ""));
        ready.get(20, TimeUnit.SECONDS);
        FrameTransport transport = switch (push) {
            case WEBSOCKET_BGRA, WEBSOCKET_I420 -> socket::sendBinary;
            case HTTP_I420 -> frameStream.get(10, TimeUnit.SECONDS)::sendRaw;
            case SCHEME_I420 -> scheme;
            case DEVTOOLS_I420 -> new FrameTransport.DevTools(page);
        };
        this.sender = Thread.ofPlatform().daemon().name("Bench-Push").start(() -> sendFrames(transport));
    }

    /** What the page found out about this computer. */
    JsonObject capabilities() {
        return ready.join();
    }

    String error() {
        return error;
    }

    void requestKeyframe() {
        keyframeWanted = true;
    }

    /**
     * On Chromium's paint thread; the buffer is only valid during the call.
     *
     * @return timestamp of the picture in microseconds
     */
    long onPaint(ByteBuffer bgra, Rectangle[] dirtyRects, int width, int height) {
        long start = System.nanoTime();
        long ptsUs = (start - epochNanos) / 1000;
        if (width != settings.width || height != settings.height) {
            return ptsUs;
        }
        synchronized (lock) {
            if (i420 != null) {
                i420.update(bgra, latestPtsUs == 0 ? null : dirtyRects); // The first call needs the whole page
            } else {
                filling.clear().position(HEADER);
                filling.put(bgra.slice());
            }
            latestPtsUs = ptsUs;
            if (fresh) {
                replaced.incrementAndGet();
            }
            fresh = true;
            lock.notifyAll();
        }
        prepareMs.add((System.nanoTime() - start) / 1e6);
        return ptsUs;
    }

    private void sendFrames(FrameTransport transport) {
        try {
            while (true) {
                synchronized (lock) {
                    while (!closed && (!fresh || inFlight >= MAX_IN_FLIGHT)) {
                        lock.wait();
                    }
                    if (closed) {
                        return;
                    }
                    fresh = false;
                    inFlight++;
                    if (i420 != null) {
                        sending.clear().position(HEADER);
                        i420.writeTo(sending);
                    } else {
                        ByteBuffer filled = filling;
                        filling = sending;
                        sending = filled;
                    }
                    sending.putInt(0, inFlight).putInt(4, keyframeWanted ? 1 : 0).putDouble(8, latestPtsUs)
                            .putInt(16, i420 != null ? 1 : 0);
                    keyframeWanted = false;
                }
                transport.send(sending.clear());
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (!closed) {
                error = String.valueOf(e);
            }
        }
    }

    private final class PageSocket implements LoopbackServer.SocketHandler {
        @Override
        public void onOpen(LoopbackServer.Connection connection) {
            socket = connection;
        }

        @Override
        public void onMessage(WebSocketFrames.Message message) {
            if (message.opcode() == WebSocketFrames.TEXT) {
                onReport(JsonParser.parseString(message.text()).getAsJsonObject());
                return;
            }
            ByteBuffer data = ByteBuffer.wrap(message.data()).order(ByteOrder.LITTLE_ENDIAN);
            if (data.get(0) == 2) {
                synchronized (lock) {
                    inFlight--;
                    lock.notifyAll();
                }
                return;
            }
            boolean keyframe = data.get(1) == 1;
            int layer = data.get(2);
            long ptsUs = (long) data.getDouble(8);
            byte[] body = new byte[data.capacity() - 16];
            data.get(16, body);
            encodeLatencyMs.add((System.nanoTime() - epochNanos) / 1e6 - ptsUs / 1e3);
            encodedFrames.incrementAndGet();
            encodedBytes.addAndGet(body.length);
            if (layer == 0) {
                baseIndex++;
            }
            sink.accept(new StreamPacket(StreamPacket.Type.VIDEO, ++sequence, baseIndex, ptsUs, keyframe, layer, body));
        }

        private void onReport(JsonObject report) {
            if (report.has("error")) {
                error = report.get("error").getAsString();
                ready.completeExceptionally(new IllegalStateException(error));
            } else if (report.has("ready")) {
                ready.complete(report);
            } else if (report.has("decoder")) {
                sink.accept(StreamPacket.text(StreamPacket.Type.CONFIG, report.get("decoder").toString()));
            } else if (report.has("maxQueue")) {
                maxEncoderQueue = report.get("maxQueue").getAsInt();
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        if (scheme != null) {
            scheme.close();
        }
        chromium.close(page);
        if (socket != null) {
            socket.close();
        }
        frameStream.thenAccept(LoopbackServer.Connection::close);
    }
}

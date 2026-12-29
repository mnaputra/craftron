package io.github.mnaputra.craftron.bench;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import org.cef.browser.CefPaintEvent;
import org.cef.browser.CraftronOsrBrowser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The viewer process: receives a stream over TCP, has a Chromium page decode it, and writes the pictures into a
 * {@link BrowserFrameBuffer}. Started by {@link ViewerLink}.
 */
public final class ViewerMain {
    private static final long KEYFRAME_REQUEST_NANOS = 500_000_000L;

    private final int width;
    private final int height;
    private final DataOutputStream out;
    private final BrowserFrameBuffer frameBuffer;
    private final Map<Integer, Long> timestamps = new ConcurrentHashMap<>();
    private final CompletableFuture<LoopbackServer.Connection> page = new CompletableFuture<>();
    private final CompletableFuture<Void> pageReady = new CompletableFuture<>();
    private final ByteBuffer converted;
    private long lastShown = -1;

    private ViewerMain(int width, int height, DataOutputStream out) {
        this.width = width;
        this.height = height;
        this.out = out;
        this.frameBuffer = new BrowserFrameBuffer(width, height);
        this.converted = ByteBuffer.allocateDirect(width * height * 4);
    }

    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[3]);
        int height = Integer.parseInt(args[4]);
        boolean paint = args[5].equals("paint");
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), Integer.parseInt(args[2]));
             LoopbackServer server = new LoopbackServer();
             BenchChromium chromium = new BenchChromium(Path.of(args[0]), Path.of(args[1]))) {
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 1 << 16));
            ViewerMain viewer = new ViewerMain(
                    width, height, new DataOutputStream(new BufferedOutputStream(socket.getOutputStream())));
            viewer.serve(server);
            String url = server.url("127.0.0.1", "viewer") + "?w=" + width + "&h=" + height + "&pull=" + args[5] + "&delay=" + args[6];
            CraftronOsrBrowser browser;
            if (paint) {
                browser = chromium.open(url, width, height, 60, viewer.frameBuffer, null);
                browser.addOnPaintListener(viewer::onPaint);
            } else {
                browser = chromium.openHidden(url);
            }
            viewer.pageReady.get(30, TimeUnit.SECONDS);
            viewer.send(StreamPacket.text(StreamPacket.Type.STATS, "{\"ready\":true}"));
            viewer.receive(in);
            chromium.close(browser);
        }
        System.exit(0);
    }

    private void serve(LoopbackServer server) {
        server.route("viewer", request -> LoopbackServer.Response.ok("text/html", LoopbackServer.resource("viewer.html")));
        server.route("frame", request -> {
            onPixels(request.body());
            return LoopbackServer.Response.status(204);
        });
        server.socket("viewer-socket", new LoopbackServer.SocketHandler() {
            @Override
            public void onOpen(LoopbackServer.Connection connection) {
                page.complete(connection);
            }

            @Override
            public void onMessage(WebSocketFrames.Message message) throws IOException {
                if (message.opcode() == WebSocketFrames.BINARY) {
                    onPixels(message.data());
                    return;
                }
                String json = message.text();
                if (json.contains("\"ready\"")) {
                    pageReady.complete(null);
                } else {
                    send(StreamPacket.text(StreamPacket.Type.STATS, json));
                }
            }
        });
    }

    /** @param message frame number and pixels, BGRA or I420 depending on the size */
    private synchronized void onPixels(byte[] message) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN);
        int number = data.getInt();
        ByteBuffer bgra = data;
        if (data.remaining() != width * height * 4) {
            I420Frame.toBgra(message, data.position(), width, height, converted.clear());
            bgra = converted;
        }
        frameBuffer.updateFromBgra(bgra, width, height);
        shown(number, bgra);
    }

    private void receive(DataInputStream in) throws IOException {
        LoopbackServer.Connection connection = page.join();
        KeyframeGate gate = new KeyframeGate();
        long requested = System.nanoTime() - KEYFRAME_REQUEST_NANOS;
        while (true) {
            StreamPacket packet;
            try {
                packet = StreamPacket.read(in);
            } catch (EOFException e) {
                return; // The host is gone
            }
            switch (packet.type()) {
                case CONFIG -> connection.sendText(packet.text());
                case VIDEO -> {
                    if (gate.accept(packet.keyframe(), packet.layer(), packet.baseIndex())) {
                        timestamps.put(packet.sequence(), packet.ptsUs());
                        connection.sendBinary(forPage(packet));
                    } else if (System.nanoTime() - requested >= KEYFRAME_REQUEST_NANOS) {
                        requested = System.nanoTime();
                        send(StreamPacket.text(StreamPacket.Type.NEED_KEYFRAME, ""));
                    }
                }
                case AUDIO -> connection.sendBinary(forPage(packet));
                case STOP -> {
                    return;
                }
                default -> { }
            }
        }
    }

    private static ByteBuffer forPage(StreamPacket packet) {
        return ByteBuffer.allocate(16 + packet.body().length).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) (packet.type() == StreamPacket.Type.VIDEO ? 1 : 2)).put((byte) (packet.keyframe() ? 1 : 0))
                .putShort((short) 0).putInt(packet.sequence()).putDouble(packet.ptsUs()).put(packet.body()).flip();
    }

    /** Called after the page's picture was written into the frame buffer. */
    private void onPaint(CefPaintEvent event) {
        if (event.getPopup() || event.getWidth() != width || event.getHeight() != height) {
            return;
        }
        long number = TimeMarker.read(event.getRenderedFrame(), width);
        if (number > 0) {
            try {
                shown((int) number, event.getRenderedFrame());
            } catch (IOException e) {
                // The host is gone
            }
        }
    }

    private void shown(int number, ByteBuffer bgra) throws IOException {
        Long ptsUs = timestamps.remove(number);
        if (number == lastShown || ptsUs == null) {
            return;
        }
        lastShown = number;
        timestamps.keySet().removeIf(older -> older < number);
        send(new StreamPacket(StreamPacket.Type.SHOWN, number, 0, ptsUs, false, 0, Thumbnail.of(bgra, width, height)));
    }

    private void send(StreamPacket packet) throws IOException {
        synchronized (out) {
            packet.write(out);
        }
    }
}

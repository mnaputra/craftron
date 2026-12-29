package io.github.mnaputra.craftron.bench;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Starts a viewer as a process of its own and streams to it over TCP on this computer, dropping frames like a relay
 * with a slow viewer would. The viewer answers with every frame it shows, so latency is measured on one clock and
 * includes the way back.
 */
final class ViewerLink implements AutoCloseable {
    private static final int MAX_QUEUED = 60;

    enum Pull {
        PAINT("off-screen paint", "paint"),
        POST_BGRA("HTTP POST, BGRA", "post-bgra"),
        POST_I420("HTTP POST, I420", "post-i420"),
        SOCKET_I420("WebSocket, I420", "socket-i420");

        final String label;
        final String script;

        Pull(String label, String script) {
            this.label = label;
            this.script = script;
        }
    }

    private final Process process;
    private final Socket socket;
    private final DataOutputStream out;
    private final SourcePage source;
    private final FrameDropper dropper;
    private final Runnable requestKeyframe;
    private final long epochNanos;
    private final ArrayDeque<StreamPacket> queue = new ArrayDeque<>();
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private boolean closed;
    private double lastShownMs = Double.NaN;

    final Samples latencyMs = new Samples();
    final Samples gapsMs = new Samples();
    final Samples colorDifference = new Samples();
    final AtomicInteger shown = new AtomicInteger();
    final AtomicInteger keyframeRequests = new AtomicInteger();
    final ConcurrentLinkedDeque<Long> beeps = new ConcurrentLinkedDeque<>();
    volatile int maxQueued;
    volatile JsonObject stats = new JsonObject();

    /**
     * @param delayMs         how long the viewer holds back pictures and sound to even out their arrival
     * @param requestKeyframe called when the viewer cannot continue without one
     */
    ViewerLink(Path directory, Path bundle, EncoderSession.Settings settings, Pull pull, int delayMs, FrameDropper dropper,
               SourcePage source, long epochNanos, Runnable requestKeyframe) throws Exception {
        this.source = source;
        this.dropper = dropper;
        this.epochNanos = epochNanos;
        this.requestKeyframe = requestKeyframe;
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(30_000);
            ProcessBuilder builder = new ProcessBuilder(List.of(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx256m",
                    "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                    ViewerMain.class.getName(), bundle.toString(), directory.resolve("viewer-profile").toString(), String.valueOf(server.getLocalPort()),
                    String.valueOf(settings.width()), String.valueOf(settings.height()), pull.script, String.valueOf(delayMs)));
            process = builder.inheritIO().start();
            socket = server.accept();
        }
        socket.setTcpNoDelay(true);
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 1 << 16));
        Thread.ofPlatform().daemon().name("Bench-Viewer-Read").start(this::readAll);
        Thread.ofPlatform().daemon().name("Bench-Viewer-Write").start(this::writeAll);
        ready.get(40, TimeUnit.SECONDS);
    }

    ProcessHandle process() {
        return process.toHandle();
    }

    /** Never waits for the viewer. */
    void offer(StreamPacket packet) {
        if (packet.type() == StreamPacket.Type.VIDEO && dropper.drops(packet.keyframe(), packet.layer())) {
            return;
        }
        synchronized (queue) {
            if (queue.size() >= MAX_QUEUED) {
                queue.removeIf(queued -> queued.type() == StreamPacket.Type.VIDEO);
            }
            queue.add(packet);
            maxQueued = Math.max(maxQueued, queue.size());
            queue.notifyAll();
        }
    }

    private void writeAll() {
        try {
            while (true) {
                StreamPacket packet;
                synchronized (queue) {
                    while (queue.isEmpty()) {
                        if (closed) {
                            return;
                        }
                        queue.wait();
                    }
                    packet = queue.poll();
                }
                packet.write(out);
            }
        } catch (IOException | InterruptedException e) {
            // The viewer is gone
        }
    }

    private void readAll() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            while (true) {
                StreamPacket packet = StreamPacket.read(in);
                switch (packet.type()) {
                    case SHOWN -> onShown(packet);
                    case NEED_KEYFRAME -> {
                        keyframeRequests.incrementAndGet();
                        requestKeyframe.run();
                    }
                    case STATS -> onStats(JsonParser.parseString(packet.text()).getAsJsonObject());
                    default -> { }
                }
            }
        } catch (IOException e) {
            ready.completeExceptionally(e);
        }
    }

    private void onShown(StreamPacket packet) {
        double now = (System.nanoTime() - epochNanos) / 1e6;
        shown.incrementAndGet();
        latencyMs.add(now - packet.ptsUs() / 1e3);
        if (!Double.isNaN(lastShownMs)) {
            gapsMs.add(now - lastShownMs);
        }
        lastShownMs = now;
        byte[] original = source.thumbnailAt(packet.ptsUs());
        if (original != null) {
            colorDifference.add(Thumbnail.difference(original, packet.body()));
        }
    }

    private void onStats(JsonObject json) {
        if (json.has("ready")) {
            ready.complete(null);
            return;
        }
        json.getAsJsonArray("beeps").forEach(beep -> beeps.add(beep.getAsLong()));
        stats = json;
    }

    @Override
    public void close() throws Exception {
        offer(StreamPacket.text(StreamPacket.Type.STOP, ""));
        synchronized (queue) {
            closed = true;
            queue.notifyAll();
        }
        if (!process.waitFor(12, TimeUnit.SECONDS)) {
            process.destroyForcibly();
        }
        socket.close();
    }
}

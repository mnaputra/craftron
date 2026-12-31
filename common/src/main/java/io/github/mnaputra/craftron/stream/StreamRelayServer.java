package io.github.mnaputra.craftron.stream;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.stream.KeyframeRingBuffer;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.AudioChunk;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Goodbye;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Hello;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.NeedKeyframe;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Ping;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Pong;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.StreamStats;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dedicated secondary TCP relay server for Mode B single-browser streaming.
 * <p>
 * Runs completely off Minecraft's Netty gameplay channel (default port {@code 25575}) using Java 25 virtual threads.
 * Every socket must authenticate via {@link Hello} against an active {@code (screenKey, hostEpoch, authToken)}
 * registered by the Minecraft server. Slow viewers drop upper temporal layers first, then jump to the next keyframe,
 * so neither gameplay nor fast viewers ever stutter.
 */
public final class StreamRelayServer implements AutoCloseable {
    private static final int HANDSHAKE_TIMEOUT_MS = 5_000;
    private static final long KEYFRAME_REQ_COOLDOWN_NANOS = 1_500_000_000L;

    private final int configuredPort;
    private final int maxHostedScreens;
    private final Map<String, ScreenChannel> channels = new ConcurrentHashMap<>();
    private volatile ServerSocket serverSocket;
    private volatile boolean running;

    public StreamRelayServer(int port, int maxHostedScreens) {
        this.configuredPort = port;
        this.maxHostedScreens = Math.max(1, maxHostedScreens);
    }

    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        ServerSocket sock = new ServerSocket(configuredPort);
        this.serverSocket = sock;
        this.running = true;
        Thread.ofVirtual().name("Craftron-StreamRelay-Accept").start(() -> acceptLoop(sock));
        CraftronConstants.LOGGER.info("Craftron Mode B StreamRelayServer listening on TCP port {}", sock.getLocalPort());
    }

    public int boundPort() {
        ServerSocket sock = this.serverSocket;
        return sock != null ? sock.getLocalPort() : configuredPort;
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * Authorizes a screen for Mode B streaming at {@code hostEpoch} with {@code authToken}.
     * Re-registering the same {@code (hostEpoch, authToken)} (e.g. during in-place quality step-down) is a no-op
     * that preserves active host and viewer sockets. Replaces any older epoch and closes stale sockets cleanly.
     */
    public boolean registerSession(String screenKey, int hostEpoch, String authToken) {
        ScreenChannel existing = channels.get(screenKey);
        if (existing != null && !existing.closed
                && existing.hostEpoch == hostEpoch && existing.authToken.equals(authToken)) {
            return true;
        }
        if (existing == null && channels.size() >= maxHostedScreens) {
            return false;
        }
        ScreenChannel previous = channels.put(screenKey, new ScreenChannel(screenKey, hostEpoch, authToken));
        if (previous != null) {
            previous.closeAll("New host epoch");
        }
        return true;
    }

    public void revokeSession(String screenKey, String reason) {
        ScreenChannel removed = channels.remove(screenKey);
        if (removed != null) {
            removed.closeAll(reason);
        }
    }

    public int activeScreenCount() {
        return channels.size();
    }

    private void acceptLoop(ServerSocket sock) {
        while (running && !sock.isClosed()) {
            try {
                Socket client = sock.accept();
                client.setTcpNoDelay(true);
                Thread.ofVirtual().name("Craftron-Relay-Client").start(() -> handleSocket(client));
            } catch (IOException e) {
                if (running) {
                    CraftronConstants.LOGGER.warn("StreamRelayServer accept error", e);
                }
            }
        }
    }

    private void handleSocket(Socket socket) {
        try (socket) {
            socket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 65536));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 65536));
            Frame first = StreamFrameCodec.read(in);
            if (!(first instanceof Hello hello)) {
                StreamFrameCodec.write(out, new Goodbye("Expected HELLO"));
                return;
            }
            ScreenChannel channel = channels.get(hello.screenKey());
            if (channel == null || channel.hostEpoch != hello.hostEpoch() || !channel.authToken.equals(hello.authToken())) {
                CraftronConstants.LOGGER.warn("StreamRelayServer rejected role {} for {} epoch {} from {}",
                        hello.role(), hello.screenKey(), hello.hostEpoch(), socket.getRemoteSocketAddress());
                StreamFrameCodec.write(out, new Goodbye("Unauthorized or stale epoch"));
                return;
            }
            socket.setSoTimeout(0);
            if (hello.role() == StreamFrameCodec.ROLE_HOST_INGEST) {
                CraftronConstants.LOGGER.info("StreamRelayServer host attached for {} epoch {} from {}",
                        hello.screenKey(), hello.hostEpoch(), socket.getRemoteSocketAddress());
                channel.serveHost(socket, in, out);
            } else if (hello.role() == StreamFrameCodec.ROLE_VIEWER_SUB) {
                CraftronConstants.LOGGER.info("StreamRelayServer viewer attached for {} epoch {} from {}",
                        hello.screenKey(), hello.hostEpoch(), socket.getRemoteSocketAddress());
                channel.serveViewer(socket, in, out);
            } else {
                StreamFrameCodec.write(out, new Goodbye("Unknown role"));
            }
        } catch (IOException ignored) {
            // Disconnected cleanly or timed out
        }
    }

    @Override
    public synchronized void close() {
        running = false;
        for (ScreenChannel channel : channels.values()) {
            channel.closeAll("Server stopping");
        }
        channels.clear();
        ServerSocket sock = this.serverSocket;
        this.serverSocket = null;
        if (sock != null) {
            try {
                sock.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }
    }

    private static final class ScreenChannel {
        final String screenKey;
        final int hostEpoch;
        final String authToken;
        final KeyframeRingBuffer ringBuffer = new KeyframeRingBuffer();
        final Set<ViewerConn> viewers = ConcurrentHashMap.newKeySet();
        final AtomicLong lastKeyframeReqNanos = new AtomicLong();
        volatile HostConn host;
        volatile boolean closed;

        ScreenChannel(String screenKey, int hostEpoch, String authToken) {
            this.screenKey = screenKey;
            this.hostEpoch = hostEpoch;
            this.authToken = authToken;
        }

        void serveHost(Socket socket, DataInputStream in, DataOutputStream out) throws IOException {
            HostConn conn = new HostConn(socket, out);
            HostConn prev = this.host;
            this.host = conn;
            if (prev != null) {
                prev.closeQuietly();
            }
            boolean loggedCfg = false;
            boolean loggedVideo = false;
            boolean loggedAudio = false;
            try {
                while (!closed && !socket.isClosed()) {
                    Frame frame = StreamFrameCodec.read(in);
                    switch (frame) {
                        case DecoderConfig cfg -> {
                            if (!loggedCfg) {
                                loggedCfg = true;
                                CraftronConstants.LOGGER.info(
                                        "StreamRelayServer relaying DecoderConfig for {} epoch {} (viewers={})",
                                        screenKey, hostEpoch, viewers.size());
                            }
                            ringBuffer.onConfig(cfg);
                            fanOut(cfg);
                        }
                        case VideoChunk v -> {
                            if (!loggedVideo) {
                                loggedVideo = true;
                                CraftronConstants.LOGGER.info(
                                        "StreamRelayServer relaying first VideoChunk for {} epoch {} (key={}, {} bytes, layer={}, viewers={})",
                                        screenKey, hostEpoch, v.keyframe(), v.data().length, v.temporalLayer(), viewers.size());
                            }
                            ringBuffer.onVideo(v);
                            fanOut(v);
                        }
                        case AudioChunk a -> {
                            if (!loggedAudio) {
                                loggedAudio = true;
                                CraftronConstants.LOGGER.info(
                                        "StreamRelayServer relaying first AudioChunk for {} epoch {} ({} bytes, {} Hz, viewers={})",
                                        screenKey, hostEpoch, a.data().length, a.sampleRate(), viewers.size());
                            }
                            fanOut(a);
                        }
                        case StreamStats s -> fanOut(s);
                        case Ping p -> conn.send(new Pong(p.sentNanos()));
                        case Goodbye g -> {
                            return;
                        }
                        default -> {}
                    }
                }
            } catch (EOFException ignored) {
                // Host disconnected
            } finally {
                if (this.host == conn) {
                    this.host = null;
                }
                conn.closeQuietly();
            }
        }

        void serveViewer(Socket socket, DataInputStream in, DataOutputStream out) throws IOException {
            ViewerConn viewer = new ViewerConn(socket, out);
            List<Frame> initial = ringBuffer.snapshotForNewViewer();
            for (Frame f : initial) {
                viewer.offer(f);
            }
            viewers.add(viewer);
            Thread writer = Thread.ofVirtual().name("Craftron-Relay-ViewerWrite").start(viewer::writeLoop);
            requestKeyframeThrottled();
            try {
                while (!closed && !socket.isClosed() && !viewer.closed) {
                    Frame frame = StreamFrameCodec.read(in);
                    switch (frame) {
                        case NeedKeyframe ignored -> requestKeyframeThrottled();
                        case Ping p -> viewer.offer(new Pong(p.sentNanos()));
                        case Goodbye ignored -> {
                            return;
                        }
                        default -> {}
                    }
                }
            } catch (EOFException ignored) {
                // Viewer disconnected
            } finally {
                viewers.remove(viewer);
                viewer.close();
                writer.interrupt();
            }
        }

        private void fanOut(Frame frame) {
            boolean needKey = false;
            for (ViewerConn viewer : viewers) {
                if (viewer.offer(frame)) {
                    needKey = true;
                }
            }
            if (needKey) {
                requestKeyframeThrottled();
            }
        }

        private void requestKeyframeThrottled() {
            HostConn currentHost = this.host;
            if (currentHost == null) {
                return;
            }
            long now = System.nanoTime();
            long prev = lastKeyframeReqNanos.get();
            if (now - prev >= KEYFRAME_REQ_COOLDOWN_NANOS && lastKeyframeReqNanos.compareAndSet(prev, now)) {
                currentHost.send(new NeedKeyframe(hostEpoch));
            }
        }

        void closeAll(String reason) {
            closed = true;
            HostConn h = this.host;
            if (h != null) {
                h.send(new Goodbye(reason));
                h.closeQuietly();
            }
            for (ViewerConn v : viewers) {
                v.closeWithGoodbye(reason);
            }
            viewers.clear();
            ringBuffer.clear();
        }
    }

    private static final class HostConn {
        private final Socket socket;
        private final DataOutputStream out;

        HostConn(Socket socket, DataOutputStream out) {
            this.socket = socket;
            this.out = out;
        }

        synchronized void send(Frame frame) {
            try {
                StreamFrameCodec.write(out, frame);
            } catch (IOException ignored) {
                closeQuietly();
            }
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }
    }

    private static final class ViewerConn {
        private final Socket socket;
        private final DataOutputStream out;
        private final Object writeLock = new Object();
        private final ArrayDeque<Frame> queue = new ArrayDeque<>();
        volatile boolean closed;

        ViewerConn(Socket socket, DataOutputStream out) {
            this.socket = socket;
            this.out = out;
        }

        boolean offer(Frame frame) {
            if (closed) {
                return false;
            }
            synchronized (queue) {
                boolean hardDrop = KeyframeRingBuffer.offerToViewerQueue(
                        queue, frame, KeyframeRingBuffer.SOFT_DROP_THRESHOLD, KeyframeRingBuffer.HARD_DROP_THRESHOLD);
                queue.notifyAll();
                return hardDrop;
            }
        }

        void writeLoop() {
            try {
                while (!closed) {
                    Frame next;
                    synchronized (queue) {
                        while (!closed && queue.isEmpty()) {
                            queue.wait(2000);
                        }
                        if (closed) {
                            return;
                        }
                        next = queue.pollFirst();
                    }
                    if (next != null) {
                        synchronized (writeLock) {
                            if (closed) {
                                return;
                            }
                            StreamFrameCodec.write(out, next);
                        }
                    }
                }
            } catch (IOException | InterruptedException ignored) {
                close();
            }
        }

        void closeWithGoodbye(String reason) {
            closed = true;
            synchronized (queue) {
                queue.clear();
                queue.notifyAll();
            }
            synchronized (writeLock) {
                try {
                    StreamFrameCodec.write(out, new Goodbye(reason));
                } catch (IOException ignored) {
                    // Best effort
                }
            }
            try {
                socket.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }

        void close() {
            closed = true;
            synchronized (queue) {
                queue.notifyAll();
            }
            try {
                socket.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }
    }
}

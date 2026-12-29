package io.github.mnaputra.craftron.browser.stream;

import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Hello;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Ping;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Pong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * Asynchronous TCP client connecting a Mode B host or viewer to the server's dedicated {@code StreamRelayServer}.
 * <p>
 * Outbound writes are queued and bounded so slow networks never stall Chromium's paint thread or Minecraft's main
 * thread. Connection failures invoke {@code onFailed} so viewers can fall back seamlessly to Mode A.
 */
public final class StreamRelayClient implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron-StreamClient");
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int MAX_OUTBOUND_QUEUE = 48;

    public interface Listener {
        void onConnected();

        void onFrame(Frame frame);

        void onDisconnected(String reason, boolean connectFailed);
    }

    private final String host;
    private final int port;
    private final Hello hello;
    private final Listener listener;
    private final ArrayDeque<Frame> outbound = new ArrayDeque<>();
    private volatile boolean closed;
    private volatile Socket socket;
    private volatile boolean connected;

    public StreamRelayClient(String host, int port, Hello hello, Listener listener) {
        this.host = host;
        this.port = port;
        this.hello = hello;
        this.listener = listener;
        Thread.ofVirtual().name("Craftron-RelayClient-" + (hello.role() == StreamFrameCodec.ROLE_HOST_INGEST ? "Host" : "Viewer"))
                .start(this::run);
    }

    public boolean isConnected() {
        return connected && !closed;
    }

    public void send(Frame frame) {
        if (closed) {
            return;
        }
        synchronized (outbound) {
            if (outbound.size() >= MAX_OUTBOUND_QUEUE) {
                outbound.removeIf(f -> f instanceof StreamFrameCodec.VideoChunk v && !v.keyframe() && v.temporalLayer() > 0);
                if (outbound.size() >= MAX_OUTBOUND_QUEUE) {
                    outbound.removeIf(f -> f instanceof StreamFrameCodec.VideoChunk);
                }
            }
            outbound.addLast(frame);
            outbound.notifyAll();
        }
    }

    private void run() {
        Socket sock = new Socket();
        this.socket = sock;
        try {
            sock.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            sock.setTcpNoDelay(true);
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream(), 65536));
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 65536));
            StreamFrameCodec.write(out, hello);
            connected = true;
            listener.onConnected();

            Thread writer = Thread.ofVirtual().name("Craftron-RelayClient-Write").start(() -> writeLoop(out));
            try {
                while (!closed) {
                    Frame frame = StreamFrameCodec.read(in);
                    if (frame instanceof Ping ping) {
                        send(new Pong(ping.sentNanos()));
                    } else if (frame instanceof StreamFrameCodec.Goodbye bye) {
                        listener.onDisconnected(bye.reason(), false);
                        return;
                    } else {
                        listener.onFrame(frame);
                    }
                }
            } finally {
                closed = true;
                synchronized (outbound) {
                    outbound.notifyAll();
                }
                writer.interrupt();
            }
        } catch (IOException e) {
            if (!closed) {
                boolean connectFailed = !connected;
                LOGGER.info("Stream relay connection ended ({}:{}): {}", host, port, e.getMessage());
                listener.onDisconnected(e.getMessage() != null ? e.getMessage() : "IO error", connectFailed);
            }
        } finally {
            connected = false;
            closeQuietly(sock);
        }
    }

    private void writeLoop(DataOutputStream out) {
        try {
            while (!closed) {
                Frame frame;
                synchronized (outbound) {
                    while (!closed && outbound.isEmpty()) {
                        outbound.wait(2000);
                        if (!closed && outbound.isEmpty()) {
                            outbound.addLast(new Ping(System.nanoTime()));
                        }
                    }
                    if (closed) {
                        return;
                    }
                    frame = outbound.pollFirst();
                }
                StreamFrameCodec.write(out, frame);
            }
        } catch (IOException | InterruptedException ignored) {
            close();
        }
    }

    @Override
    public void close() {
        closed = true;
        connected = false;
        synchronized (outbound) {
            outbound.notifyAll();
        }
        closeQuietly(socket);
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // Best effort
            }
        }
    }
}

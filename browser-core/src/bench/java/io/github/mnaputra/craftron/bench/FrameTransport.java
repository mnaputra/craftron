package io.github.mnaputra.craftron.bench;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefDevToolsClient;
import org.cef.browser.CefFrame;
import org.cef.browser.CraftronOsrBrowser;
import org.cef.callback.CefCallback;
import org.cef.callback.CefSchemeHandlerFactory;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Map;

/** One way to hand uncompressed pictures from Java to the encoder page. The buffer may be reused after the call. */
interface FrameTransport {
    void send(ByteBuffer message) throws IOException, InterruptedException;

    /** The page asks for every picture with {@code fetch()}, which Chromium answers through a JCEF callback. */
    final class Scheme implements FrameTransport, CefSchemeHandlerFactory {
        static final String DOMAIN = "craftron-bench.invalid";
        private final Object lock = new Object();
        private Handler waiting;
        private boolean closed;

        @Override
        public CefResourceHandler create(CefBrowser browser, CefFrame frame, String scheme, CefRequest request) {
            return new Handler();
        }

        @Override
        public void send(ByteBuffer message) throws InterruptedException {
            Handler handler;
            synchronized (lock) {
                while (waiting == null) {
                    if (closed) {
                        return;
                    }
                    lock.wait();
                }
                handler = waiting;
                waiting = null;
                handler.message = message;
            }
            handler.callback.Continue();
            synchronized (lock) {
                while (!handler.finished && !closed) {
                    lock.wait();
                }
            }
        }

        void close() {
            synchronized (lock) {
                closed = true;
                lock.notifyAll();
            }
        }

        private final class Handler extends CefResourceHandlerAdapter {
            private CefCallback callback;
            private ByteBuffer message;
            private boolean finished;

            @Override
            public boolean processRequest(CefRequest request, CefCallback callback) {
                synchronized (lock) {
                    this.callback = callback;
                    waiting = this;
                    lock.notifyAll();
                }
                return true;
            }

            @Override
            public void getResponseHeaders(CefResponse response, IntRef length, StringRef redirectUrl) {
                response.setStatus(200);
                response.setMimeType("application/octet-stream");
                response.setHeaderMap(Map.of("Access-Control-Allow-Origin", "*", "Cache-Control", "no-store"));
                length.set(message.remaining());
            }

            @Override
            public boolean readResponse(byte[] target, int limit, IntRef count, CefCallback callback) {
                int length = Math.min(limit, message.remaining());
                if (length > 0) {
                    message.get(target, 0, length);
                    count.set(length);
                    return true;
                }
                finish();
                return false;
            }

            @Override
            public void cancel() {
                finish();
            }

            private void finish() {
                synchronized (lock) {
                    finished = true;
                    lock.notifyAll();
                }
            }
        }
    }

    /** The DevTools protocol only knows JSON, so pictures travel as base64 text. Measured for comparison only. */
    final class DevTools implements FrameTransport {
        private final CefDevToolsClient client;

        DevTools(CraftronOsrBrowser browser) {
            this.client = browser.getDevToolsClient();
        }

        @Override
        public void send(ByteBuffer message) {
            byte[] data = new byte[message.remaining()];
            message.get(data);
            client.executeDevToolsMethod("Runtime.evaluate",
                    "{\"expression\":\"push('" + Base64.getEncoder().encodeToString(data) + "')\"}").join();
        }
    }
}

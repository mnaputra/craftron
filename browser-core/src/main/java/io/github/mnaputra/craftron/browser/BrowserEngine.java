package io.github.mnaputra.craftron.browser;

import io.github.mnaputra.craftron.browser.stream.HostStreamHandle;
import io.github.mnaputra.craftron.browser.stream.RemoteInputSink;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Lifecycle manager for the embedded Chromium engine.
 * Completely independent of Minecraft APIs so engine upgrades never break mod code.
 */
public interface BrowserEngine {

    void startAsync(BrowserConfig config, ProgressListener listener);

    BrowserStatus status();

    float downloadProgress();

    String statusMessage();

    BrowserSurface createSurface(String initialUrl, int width, int height);

    /**
     * Creates a Mode B host browser backed by a blank ephemeral request context so the host player's personal cookies,
     * Google/YouTube logins, and browsing history are never shared with viewers.
     */
    default BrowserSurface createIsolatedHostSurface(String initialUrl, int width, int height) {
        return createSurface(initialUrl, width, height);
    }

    /**
     * Attaches a Mode B VP8+Opus encoder/publisher to a host surface and streams it to the server's relay port.
     */
    default HostStreamHandle startHostStream(
            BrowserSurface hostSurface,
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
        throw new UnsupportedOperationException("Mode B streaming is not supported by this engine");
    }

    /**
     * Creates a lightweight Mode B viewer {@link BrowserSurface} receiving VP8+Opus frames from the relay server.
     *
     * @param onStreamEnded invoked with {@code (reason, connectFailed)} if the relay disconnects or cannot be reached
     */
    default BrowserSurface createViewerStreamSurface(
            String relayHost,
            int relayPort,
            String screenKey,
            int hostEpoch,
            String authToken,
            int width,
            int height,
            RemoteInputSink inputSink,
            BiConsumer<String, Boolean> onStreamEnded
    ) {
        throw new UnsupportedOperationException("Mode B streaming is not supported by this engine");
    }

    /**
     * Decides about every navigation, including redirects, before anything is requested from the target.
     * Called on Chromium's thread.
     */
    void setNavigationFilter(NavigationFilter filter);

    void shutdown();

    @FunctionalInterface
    interface NavigationFilter {
        /**
         * @param mainFrame {@code false} for frames embedded in a page
         * @return whether the frame may load the URL
         */
        boolean allows(String url, boolean mainFrame);
    }

    @FunctionalInterface
    interface ProgressListener {
        void onProgress(BrowserStatus status, float progress01, String message);
    }
}

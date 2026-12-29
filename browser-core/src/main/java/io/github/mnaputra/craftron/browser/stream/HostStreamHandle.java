package io.github.mnaputra.craftron.browser.stream;

/**
 * Active handle for a Mode B host publishing a live {@code BrowserSurface} to the server relay.
 */
public interface HostStreamHandle extends AutoCloseable {
    boolean isConnected();

    boolean isCorsAudioBlocked();

    int currentBitrateKbps();

    void reconfigure(int width, int height, int fps, int bitrateKbps);

    default void setPressureListener(Runnable listener) {}

    @Override
    void close();
}

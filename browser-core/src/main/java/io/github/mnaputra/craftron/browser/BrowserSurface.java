package io.github.mnaputra.craftron.browser;

/**
 * Represents a single Chromium off-screen browser tab bound to a Videotron display.
 */
public interface BrowserSurface extends AutoCloseable {

    void loadUrl(String url);

    void reload();

    void goBack();

    void goForward();

    void resize(int width, int height);

    void setPaused(boolean paused);

    void setColorAdjust(float brightness, float contrast);

    /**
     * Future-ready spatial audio hook (Milestone 3): gain in [0..1], stereo pan in [-1..1].
     */
    void setAudioSpatial(float gain, float pan);

    /**
     * Direct pointer & keyboard interaction hooks (Milestone 2).
     */
    void sendMouseMove(int x, int y);

    void sendMouseButton(int x, int y, int button, boolean down, int clickCount);

    void sendMouseWheel(int x, int y, double deltaY);

    void sendCharTyped(char character);

    void sendKeyEvent(int glfwKeyCode, int glfwModifiers, boolean down);

    boolean canGoBack();

    boolean canGoForward();

    BrowserFrameBuffer frameBuffer();

    String currentUrl();

    boolean isLoading();

    boolean isClosed();

    @Override
    void close();
}

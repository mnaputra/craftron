package io.github.mnaputra.craftron.browser;

/**
 * Represents a single Chromium off-screen browser tab bound to a Videotron display.
 */
public interface BrowserSurface extends AutoCloseable {

    void loadUrl(String url);

    void reload();

    void goBack();

    void goForward();

    /**
     * Call it periodically even if the size stays the same: a page that does not move can be left with a frame of
     * the previous size.
     */
    void resize(int width, int height);

    /**
     * Drops repainting to 1 FPS; media keeps playing, see {@link #setMediaPaused(boolean)}. Ignored until the
     * native browser exists, so callers should re-apply it periodically; the same goes for
     * {@link #setMediaPaused(boolean)} and {@link #setFrameRate(int)}.
     */
    void setPaused(boolean paused);

    /**
     * Pauses all playing media on the page, or resumes the media paused this way. While paused, call it
     * periodically so documents that finish loading in the meantime are paused too.
     */
    void setMediaPaused(boolean paused);

    /**
     * Sets the off-screen repaint rate while not paused, capped by the engine's configured target FPS.
     */
    void setFrameRate(int fps);

    void setColorAdjust(float brightness, float contrast);

    /**
     * Applies spatial audio to all media on the page: gain in [0..1], stereo pan in [-1..1].
     * Safe to call repeatedly; call it periodically so newly loaded pages and media pick it up.
     */
    void setAudioSpatial(float gain, float pan);

    /**
     * Direct pointer & keyboard interaction hooks (Milestone 2).
     */
    void sendMouseMove(int x, int y);

    void sendMouseButton(int x, int y, int button, boolean down, int clickCount);

    void sendMouseWheel(int x, int y, double deltaY);

    void sendCharTyped(char character);

    void sendKeyEvent(int awtKeyCode, int awtModifiers, boolean down);

    boolean canGoBack();

    boolean canGoForward();

    BrowserFrameBuffer frameBuffer();

    String currentUrl();

    /**
     * Latest known address, main media and scroll position. The scripts reporting them are installed by
     * {@link #observePage()}.
     */
    PageState pageState();

    /**
     * Keeps the page reporting its media and scroll position. Call it periodically so new documents are covered.
     */
    void observePage();

    /**
     * Makes the main media of the page play or pause, unless it is showing an advertisement.
     *
     * @param timeSeconds position to seek to, or a negative value to stay where it is
     */
    void applyMedia(boolean playing, double timeSeconds, double rate);

    void scrollTo(int x, int y);

    boolean isLoading();

    boolean isClosed();

    @Override
    void close();
}

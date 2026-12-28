package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import org.cef.browser.CraftronOsrBrowser;

import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * {@link BrowserSurface} backed by a live {@link CraftronOsrBrowser} instance.
 */
final class JcefBrowserSurface implements BrowserSurface {
    /** Unchanged audio parameters are re-sent at this interval to reach new documents and media. */
    private static final long AUDIO_REFRESH_NANOS = 500_000_000L;
    private static final float AUDIO_EPSILON = 0.005f;
    private static final long MEDIA_PAUSE_REFRESH_NANOS = 1_000_000_000L;

    private final CraftronOsrBrowser browser;
    private final BrowserFrameBuffer frameBuffer;
    private final int maxFps;
    private final Consumer<JcefBrowserSurface> onClose;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile String lastRequestedUrl;
    private volatile boolean paused;
    private volatile int frameRate;
    private float sentGain = -1f;
    private float sentPan;
    private long audioSentNanos;
    private boolean mediaPaused;
    private long mediaPauseSentNanos;

    JcefBrowserSurface(
            CraftronOsrBrowser browser,
            BrowserFrameBuffer frameBuffer,
            String initialUrl,
            int maxFps,
            Consumer<JcefBrowserSurface> onClose
    ) {
        this.browser = browser;
        this.frameBuffer = frameBuffer;
        this.lastRequestedUrl = initialUrl;
        this.maxFps = maxFps;
        this.onClose = onClose;
        this.frameRate = maxFps;
    }

    @Override
    public void loadUrl(String url) {
        if (closed.get()) {
            return;
        }
        String safe = UrlSanitizer.sanitize(url);
        this.lastRequestedUrl = safe;
        browser.loadURL(safe);
    }

    @Override
    public void reload() {
        if (!closed.get()) {
            browser.reload();
        }
    }

    @Override
    public void goBack() {
        if (!closed.get() && browser.canGoBack()) {
            browser.goBack();
        }
    }

    @Override
    public void goForward() {
        if (!closed.get() && browser.canGoForward()) {
            browser.goForward();
        }
    }

    @Override
    public void resize(int width, int height) {
        if (!closed.get()) {
            browser.resizeViewport(width, height);
        }
    }

    @Override
    public void setPaused(boolean paused) {
        if (closed.get() || this.paused == paused || !browser.isNativeReady()) {
            return;
        }
        this.paused = paused;
        browser.setWindowVisibility(!paused);
        browser.setWindowlessFrameRate(paused ? 1 : frameRate);
    }

    @Override
    public void setMediaPaused(boolean paused) {
        if (closed.get() || !browser.isNativeReady()) {
            return;
        }
        long now = System.nanoTime();
        boolean refresh = paused && now - mediaPauseSentNanos >= MEDIA_PAUSE_REFRESH_NANOS;
        if (mediaPaused == paused && !refresh) {
            return;
        }
        mediaPaused = paused;
        mediaPauseSentNanos = now;
        browser.executeJavaScriptInAllFrames(MediaPauseScript.build(paused), "craftron://media-pause");
    }

    @Override
    public void setFrameRate(int fps) {
        int clamped = Math.max(1, Math.min(maxFps, fps));
        if (closed.get() || this.frameRate == clamped || !browser.isNativeReady()) {
            return;
        }
        this.frameRate = clamped;
        if (!paused) {
            browser.setWindowlessFrameRate(clamped);
        }
    }

    @Override
    public void setColorAdjust(float brightness, float contrast) {
        if (frameBuffer.setColorAdjust(brightness, contrast)) {
            browser.requestRepaint();
        }
    }

    @Override
    public void setAudioSpatial(float gain, float pan) {
        if (closed.get() || !browser.isNativeReady()) {
            return;
        }
        float clampedGain = Float.isNaN(gain) ? 0f : Math.max(0f, Math.min(1f, gain));
        float clampedPan = Float.isNaN(pan) ? 0f : Math.max(-1f, Math.min(1f, pan));
        long now = System.nanoTime();
        boolean silenceChanged = (clampedGain == 0f) != (sentGain == 0f);
        boolean changed = silenceChanged
                || Math.abs(clampedGain - sentGain) > AUDIO_EPSILON
                || Math.abs(clampedPan - sentPan) > AUDIO_EPSILON;
        if (!changed && now - audioSentNanos < AUDIO_REFRESH_NANOS) {
            return;
        }
        sentGain = clampedGain;
        sentPan = clampedPan;
        audioSentNanos = now;
        browser.executeJavaScriptInAllFrames(SpatialAudioScript.build(clampedGain, clampedPan), "craftron://spatial-audio");
    }

    @Override
    public void sendMouseMove(int x, int y) {
        if (!closed.get()) {
            browser.dispatchMouseMove(x, y);
        }
    }

    @Override
    public void sendMouseButton(int x, int y, int button, boolean down, int clickCount) {
        if (closed.get()) {
            return;
        }
        int awtButton = switch (button) {
            case 0 -> MouseEvent.BUTTON1;
            case 1 -> MouseEvent.BUTTON3;
            case 2 -> MouseEvent.BUTTON2;
            default -> MouseEvent.BUTTON1;
        };
        browser.setFocus(true);
        browser.dispatchMouseButton(x, y, awtButton, down, clickCount);
    }

    @Override
    public void sendMouseWheel(int x, int y, double deltaY) {
        if (!closed.get()) {
            browser.dispatchMouseWheel(x, y, deltaY);
        }
    }

    @Override
    public void sendCharTyped(char character) {
        if (!closed.get()) {
            browser.setFocus(true);
            browser.dispatchCharTyped(character);
        }
    }

    @Override
    public void sendKeyEvent(int awtKeyCode, int awtModifiers, boolean down) {
        if (!closed.get()) {
            browser.setFocus(true);
            browser.dispatchKey(awtKeyCode, awtModifiers, down);
        }
    }

    @Override
    public boolean canGoBack() {
        return !closed.get() && browser.canGoBack();
    }

    @Override
    public boolean canGoForward() {
        return !closed.get() && browser.canGoForward();
    }

    @Override
    public BrowserFrameBuffer frameBuffer() {
        return frameBuffer;
    }

    @Override
    public String currentUrl() {
        if (closed.get()) {
            return lastRequestedUrl;
        }
        String live = browser.getURL();
        return (live == null || live.isBlank()) ? lastRequestedUrl : live;
    }

    @Override
    public boolean isLoading() {
        return !closed.get() && browser.isLoading();
    }

    @Override
    public boolean isClosed() {
        return closed.get() || browser.isBrowserClosed();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            onClose.accept(this);
            try {
                browser.closeForGood();
            } catch (Throwable ignored) {
                // Best-effort cleanup during world unload / shutdown
            }
        }
    }
}

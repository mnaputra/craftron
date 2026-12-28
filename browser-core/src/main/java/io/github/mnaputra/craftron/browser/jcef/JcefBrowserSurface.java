package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import org.cef.browser.CraftronOsrBrowser;

import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link BrowserSurface} backed by a live {@link CraftronOsrBrowser} instance.
 */
final class JcefBrowserSurface implements BrowserSurface {
    private final CraftronOsrBrowser browser;
    private final BrowserFrameBuffer frameBuffer;
    private final int activeFps;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile String lastRequestedUrl;
    private volatile boolean paused;

    JcefBrowserSurface(CraftronOsrBrowser browser, BrowserFrameBuffer frameBuffer, String initialUrl, int activeFps) {
        this.browser = browser;
        this.frameBuffer = frameBuffer;
        this.lastRequestedUrl = initialUrl;
        this.activeFps = activeFps;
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
        if (closed.get() || this.paused == paused) {
            return;
        }
        this.paused = paused;
        browser.setWindowVisibility(!paused);
        browser.setWindowlessFrameRate(paused ? 1 : activeFps);
    }

    @Override
    public void setColorAdjust(float brightness, float contrast) {
        frameBuffer.setColorAdjust(brightness, contrast);
    }

    @Override
    public void setAudioSpatial(float gain, float pan) {
        if (closed.get()) {
            return;
        }
        float clampedGain = Math.max(0f, Math.min(1f, gain));
        float clampedPan = Math.max(-1f, Math.min(1f, pan));
        String js = String.format(
                Locale.ROOT,
                "(function(g,p){try{document.querySelectorAll('video,audio').forEach(function(el){el.volume=g;});}catch(e){}})(%.3f,%.3f);",
                clampedGain, clampedPan
        );
        browser.executeJavaScript(js, "craftron://spatial-audio", 0);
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
    public void sendKeyEvent(int glfwKeyCode, int glfwModifiers, boolean down) {
        if (!closed.get()) {
            browser.setFocus(true);
            int awtKey = io.github.mnaputra.craftron.browser.GlfwToAwtKeyMapper.toAwtKeyCode(glfwKeyCode);
            int awtMods = io.github.mnaputra.craftron.browser.GlfwToAwtKeyMapper.toAwtModifiers(glfwModifiers);
            browser.dispatchKey(awtKey, awtMods, down);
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
            try {
                browser.close(true);
            } catch (Throwable ignored) {
                // Best-effort cleanup during world unload / shutdown
            }
        }
    }
}

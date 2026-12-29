package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.PageState;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.browser.stream.StreamAudioTapScript;
import org.cef.browser.CefPaintEvent;
import org.cef.browser.CraftronOsrBrowser;

import java.awt.event.MouseEvent;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * {@link BrowserSurface} backed by a live {@link CraftronOsrBrowser} instance.
 */
final class JcefBrowserSurface implements BrowserSurface, CraftronOsrBrowser.PageListener {
    /** Unchanged audio parameters are re-sent at this interval to reach new documents and media. */
    private static final long AUDIO_REFRESH_NANOS = 500_000_000L;
    private static final float AUDIO_EPSILON = 0.005f;
    private static final long MEDIA_PAUSE_REFRESH_NANOS = 1_000_000_000L;
    private static final long OBSERVE_REFRESH_NANOS = 1_000_000_000L;
    /** Documents report at least every two seconds; older reports belong to documents that are gone. */
    private static final long REPORT_LIFETIME_NANOS = 5_000_000_000L;
    private static final int MAX_REPORTING_FRAMES = 64;
    private static final long RELOAD_TIMEOUT_NANOS = 15_000_000_000L;

    private final CraftronOsrBrowser browser;
    private final BrowserFrameBuffer frameBuffer;
    private final int maxFps;
    private final Consumer<JcefBrowserSurface> onClose;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile Consumer<String> streamAudioListener;
    private volatile String lastRequestedUrl;
    private volatile boolean paused;
    private volatile int frameRate;
    private float sentGain = -1f;
    private float sentPan;
    private long audioSentNanos;
    private boolean mediaPaused;
    private long mediaPauseSentNanos;
    private final Map<String, PageReport> reports = new ConcurrentHashMap<>();
    /** Documents a reload is about to replace, which keep reporting until then. */
    private volatile Set<Long> outgoingDocuments = Set.of();
    private volatile long reloadNanos;
    private volatile String address;
    private volatile int scrollX;
    private volatile int scrollY;
    private volatile long observeSentNanos;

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
        this.address = initialUrl;
        this.observeSentNanos = System.nanoTime() - OBSERVE_REFRESH_NANOS;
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
            outgoingDocuments = reports.values().stream().map(PageReport::document).collect(Collectors.toSet());
            reloadNanos = System.nanoTime();
            reports.clear();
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
    public void onAddressChange(String newAddress) {
        reports.clear(); // They describe the previous page
        scrollX = 0;
        scrollY = 0;
        address = newAddress;
        observeSentNanos = System.nanoTime() - OBSERVE_REFRESH_NANOS;
    }

    CraftronOsrBrowser browser() {
        return browser;
    }

    void addPaintListener(Consumer<CefPaintEvent> listener) {
        browser.addOnPaintListener(listener);
    }

    void removePaintListener(Consumer<CefPaintEvent> listener) {
        browser.removeOnPaintListener(listener);
    }

    void setStreamAudioListener(Consumer<String> listener) {
        this.streamAudioListener = listener;
    }

    @Override
    public void onPageMessage(String frameId, boolean mainFrame, String message) {
        if (message != null && message.startsWith(StreamAudioTapScript.PREFIX)) {
            Consumer<String> audioListener = this.streamAudioListener;
            if (audioListener != null) {
                audioListener.accept(message.substring(StreamAudioTapScript.PREFIX.length()));
            }
            return;
        }
        PageReport report = PageReport.parse(message, System.nanoTime());
        if (report == null || reports.size() >= MAX_REPORTING_FRAMES && !reports.containsKey(frameId)) {
            return;
        }
        if (outgoingDocuments.contains(report.document())
                && report.observedNanos() - reloadNanos < RELOAD_TIMEOUT_NANOS) {
            return;
        }
        reports.put(frameId, report);
        if (mainFrame) {
            scrollX = report.scrollX();
            scrollY = report.scrollY();
        }
    }

    /**
     * @return the frame holding the main media of the page, or {@code null}
     */
    private Map.Entry<String, PageReport> mainMedia() {
        long now = System.nanoTime();
        Map.Entry<String, PageReport> best = null;
        for (Map.Entry<String, PageReport> entry : reports.entrySet()) {
            PageReport report = entry.getValue();
            if (now - report.observedNanos() > REPORT_LIFETIME_NANOS) {
                reports.remove(entry.getKey(), report);
            } else if (report.media() != null && (best == null || report.mediaArea() > best.getValue().mediaArea())) {
                best = entry;
            }
        }
        return best;
    }

    @Override
    public PageState pageState() {
        Map.Entry<String, PageReport> main = mainMedia();
        return new PageState(address, main == null ? null : main.getValue().media(), scrollX, scrollY);
    }

    @Override
    public void observePage() {
        long now = System.nanoTime();
        if (closed.get() || !browser.isNativeReady() || now - observeSentNanos < OBSERVE_REFRESH_NANOS) {
            return;
        }
        observeSentNanos = now;
        browser.executeJavaScriptInAllFrames(PageSyncScript.INSTALL, "craftron://page-sync");
    }

    @Override
    public void applyMedia(boolean playing, double timeSeconds, double rate) {
        Map.Entry<String, PageReport> main = mainMedia();
        if (!closed.get() && main != null) {
            browser.executeJavaScriptInFrame(
                    main.getKey(), PageSyncScript.applyMedia(playing, timeSeconds, rate), "craftron://page-sync");
        }
    }

    @Override
    public void scrollTo(int x, int y) {
        if (!closed.get() && browser.isNativeReady()) {
            browser.executeJavaScript(PageSyncScript.scrollTo(x, y), "craftron://page-sync", 0);
        }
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

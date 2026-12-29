package org.cef.browser;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.WheelRotation;
import org.cef.CefBrowserSettings;
import org.cef.CefClient;
import org.cef.callback.CefDragData;
import org.cef.handler.CefRenderHandler;
import org.cef.handler.CefScreenInfo;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

/**
 * Pure off-screen Chromium browser subclassing {@link CefBrowser_N} directly without JOGL or Swing.
 * Receives BGRA pixel buffers on CEF's paint thread and writes them straight into a
 * {@link BrowserFrameBuffer} for upload onto a Minecraft Videotron texture.
 */
public final class CraftronOsrBrowser extends CefBrowser_N implements CefRenderHandler {
    private static final Component DUMMY_EVENT_SOURCE = new Component() {};

    private final BrowserFrameBuffer frameBuffer;
    private final List<Consumer<CefPaintEvent>> paintListeners = new CopyOnWriteArrayList<>();

    private volatile int viewWidth;
    private volatile int viewHeight;
    private volatile boolean created;
    private volatile boolean closeRequested;
    private volatile boolean focused;
    private volatile PageListener pageListener;
    private final CompletableFuture<Void> nativeClosed = new CompletableFuture<>();

    /** Receives what happens inside the page, on Chromium's threads. */
    public interface PageListener {
        void onAddressChange(String address);

        void onPageMessage(String frameId, boolean mainFrame, String message);
    }

    public CraftronOsrBrowser(
            CefClient client,
            String url,
            CefRequestContext requestContext,
            CefBrowserSettings settings,
            int initialWidth,
            int initialHeight,
            BrowserFrameBuffer frameBuffer
    ) {
        super(client, url, requestContext, null, null, settings);
        this.viewWidth = Math.max(64, initialWidth);
        this.viewHeight = Math.max(64, initialHeight);
        this.frameBuffer = frameBuffer;
    }

    @Override
    public synchronized void createImmediately() {
        if (!created && getNativeRef("CefBrowser") == 0L) {
            created = true;
            createBrowser(getClient(), 0L, getUrl(), true, false, null, getRequestContext());
        }
    }

    public void setPageListener(PageListener listener) {
        this.pageListener = listener;
    }

    public PageListener pageListener() {
        return pageListener;
    }

    /**
     * Never null: {@link CefClient} dereferences it on the CEF thread, e.g. when Tab leaves the last element.
     */
    @Override
    public Component getUIComponent() {
        return DUMMY_EVENT_SOURCE;
    }

    /**
     * Forwards only changes: {@link CefClient} answers every "got focus" callback with {@code setFocus(true)},
     * which makes CEF report focus again and recursed until the CEF thread's stack overflowed.
     */
    @Override
    public void setFocus(boolean enable) {
        if (focused != enable && isNativeReady()) {
            focused = enable;
            super.setFocus(enable);
        }
    }

    /**
     * Closes the native browser for good. JCEF vetoes every close until {@link #setCloseAllowed()}, leaving the
     * page running and audible; a browser still being created is closed by {@link #onNativeCreated()}.
     */
    public void closeForGood() {
        closeRequested = true;
        if (isNativeReady()) {
            setCloseAllowed();
            close(true);
        }
    }

    public void onNativeCreated() {
        if (closeRequested) {
            // Closing inside CEF's creation callback crashes Chromium
            SwingUtilities.invokeLater(this::closeForGood);
        }
    }

    @Override
    public synchronized void onBeforeClose() {
        super.onBeforeClose();
        nativeClosed.complete(null);
    }

    /**
     * Completes on Chromium's UI thread, while {@link CefClient} is still busy removing this browser.
     */
    public CompletableFuture<Void> nativeClosed() {
        return nativeClosed;
    }

    @Override
    public CefRenderHandler getRenderHandler() {
        return this;
    }

    @Override
    protected CefBrowser_N createDevToolsBrowser(
            CefClient client,
            String url,
            CefRequestContext context,
            CefBrowser_N parent,
            Point inspectAt
    ) {
        return new CraftronOsrBrowser(client, url, context, new CefBrowserSettings(), viewWidth, viewHeight, frameBuffer);
    }

    /**
     * Chromium may paint the new layout into one last frame of the previous size, with black bars around it, and
     * leave it at that if nothing on the page moves. Calling this again with the same size asks for a proper frame.
     */
    public void resizeViewport(int width, int height) {
        int clampedW = Math.max(64, Math.min(3840, width));
        int clampedH = Math.max(64, Math.min(2160, height));
        if (this.viewWidth != clampedW || this.viewHeight != clampedH) {
            this.viewWidth = clampedW;
            this.viewHeight = clampedH;
            if (getNativeRef("CefBrowser") != 0L) {
                wasResized(clampedW, clampedH);
            }
        } else if (frameBuffer.generation() > 0L
                && (frameBuffer.width() != clampedW || frameBuffer.height() != clampedH)) {
            requestRepaint();
        }
    }

    /**
     * Asks Chromium to paint the whole page again even though nothing on it changed.
     */
    public void requestRepaint() {
        if (isNativeReady()) {
            invalidate();
        }
    }

    /**
     * Runs a script in the main frame and every iframe (embedded players live in cross-origin iframes).
     */
    public void executeJavaScriptInAllFrames(String code, String sourceUrl) {
        if (!isNativeReady()) {
            return;
        }
        List<String> frameIds = getFrameIdentifiers();
        if (frameIds == null) {
            return;
        }
        for (String frameId : frameIds) {
            executeJavaScriptInFrame(frameId, code, sourceUrl);
        }
    }

    public void executeJavaScriptInFrame(String frameId, String code, String sourceUrl) {
        if (!isNativeReady()) {
            return;
        }
        CefFrame frame = getFrameByIdentifier(frameId);
        if (frame == null) {
            return;
        }
        try {
            if (frame.isValid()) {
                frame.executeJavaScript(code, sourceUrl, 0);
            }
        } finally {
            frame.dispose();
        }
    }

    public void dispatchMouseMove(int x, int y) {
        if (getNativeRef("CefBrowser") == 0L) {
            return;
        }
        MouseEvent ev = new MouseEvent(
                DUMMY_EVENT_SOURCE, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(),
                0, x, y, 0, false, MouseEvent.NOBUTTON
        );
        sendMouseEvent(ev);
    }

    public void dispatchMouseButton(int x, int y, int awtButton, boolean down, int clickCount) {
        if (getNativeRef("CefBrowser") == 0L) {
            return;
        }
        int id = down ? MouseEvent.MOUSE_PRESSED : MouseEvent.MOUSE_RELEASED;
        MouseEvent ev = new MouseEvent(
                DUMMY_EVENT_SOURCE, id, System.currentTimeMillis(),
                0, x, y, Math.max(1, clickCount), false, awtButton
        );
        sendMouseEvent(ev);
    }

    public void dispatchMouseWheel(int x, int y, double deltaY) {
        if (getNativeRef("CefBrowser") == 0L) {
            return;
        }
        int wheelRotation = WheelRotation.toAwtRotation(deltaY, System.getProperty("os.name", ""));
        MouseWheelEvent ev = new MouseWheelEvent(
                DUMMY_EVENT_SOURCE, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                0, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, wheelRotation
        );
        sendMouseWheelEvent(ev);
    }

    public void dispatchCharTyped(char ch) {
        if (getNativeRef("CefBrowser") == 0L) {
            return;
        }
        KeyEvent ev = new KeyEvent(
                DUMMY_EVENT_SOURCE, KeyEvent.KEY_TYPED, System.currentTimeMillis(),
                0, KeyEvent.VK_UNDEFINED, ch
        );
        sendKeyEvent(ev);
    }

    public void dispatchKey(int awtKeyCode, int awtModifiers, boolean down) {
        if (getNativeRef("CefBrowser") == 0L || awtKeyCode == KeyEvent.VK_UNDEFINED) {
            return;
        }
        int id = down ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED;
        KeyEvent ev = new KeyEvent(
                DUMMY_EVENT_SOURCE, id, System.currentTimeMillis(),
                awtModifiers, awtKeyCode, KeyEvent.CHAR_UNDEFINED
        );
        sendKeyEvent(ev);
    }

    @Override
    public Rectangle getViewRect(CefBrowser browser) {
        return new Rectangle(0, 0, viewWidth, viewHeight);
    }

    @Override
    public boolean getScreenInfo(CefBrowser browser, CefScreenInfo screenInfo) {
        Rectangle rect = new Rectangle(0, 0, viewWidth, viewHeight);
        screenInfo.Set(1.0, 32, 8, false, rect, rect);
        return true;
    }

    @Override
    public Point getScreenPoint(CefBrowser browser, Point viewPoint) {
        return new Point(viewPoint.x, viewPoint.y);
    }

    @Override
    public void onPopupShow(CefBrowser browser, boolean show) {
        // Popups (dropdowns/tooltips) are ignored
    }

    @Override
    public void onPopupSize(CefBrowser browser, Rectangle size) {
        // No-op
    }

    @Override
    public void onPaint(
            CefBrowser browser,
            boolean popup,
            Rectangle[] dirtyRects,
            ByteBuffer buffer,
            int width,
            int height
    ) {
        if (!popup && buffer != null && width > 0 && height > 0) {
            frameBuffer.updateFromBgra(buffer, width, height, dirtyRects);
        }
        if (!paintListeners.isEmpty()) {
            CefPaintEvent event = new CefPaintEvent(browser, popup, dirtyRects, buffer, width, height);
            for (Consumer<CefPaintEvent> listener : paintListeners) {
                listener.accept(event);
            }
        }
    }

    @Override
    public void addOnPaintListener(Consumer<CefPaintEvent> listener) {
        if (listener != null) {
            paintListeners.add(listener);
        }
    }

    @Override
    public void setOnPaintListener(Consumer<CefPaintEvent> listener) {
        paintListeners.clear();
        if (listener != null) {
            paintListeners.add(listener);
        }
    }

    @Override
    public void removeOnPaintListener(Consumer<CefPaintEvent> listener) {
        paintListeners.remove(listener);
    }

    @Override
    public boolean onCursorChange(CefBrowser browser, int cursorType) {
        return true;
    }

    @Override
    public boolean startDragging(CefBrowser browser, CefDragData dragData, int mask, int x, int y) {
        return false;
    }

    @Override
    public void updateDragCursor(CefBrowser browser, int operation) {
        // No-op
    }

    @Override
    public CompletableFuture<BufferedImage> createScreenshot(boolean nativeResolution) {
        CompletableFuture<BufferedImage> future = new CompletableFuture<>();
        frameBuffer.readSnapshot((w, h, pixels) -> {
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, w, h, pixels, 0, w);
            future.complete(img);
        });
        return future;
    }

    /**
     * Whether the asynchronously created native browser exists; before that, native calls are silently dropped.
     */
    public boolean isNativeReady() {
        return getNativeRef("CefBrowser") != 0L;
    }

    public boolean isBrowserClosed() {
        return isClosed();
    }
}

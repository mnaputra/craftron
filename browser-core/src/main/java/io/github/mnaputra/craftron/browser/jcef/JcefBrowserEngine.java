package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.BrowserConfig;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserStatus;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.ProfileDirectory;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.browser.stream.HostStreamHandle;
import io.github.mnaputra.craftron.browser.stream.LocalStreamBridge;
import io.github.mnaputra.craftron.browser.stream.RemoteInputSink;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.CefInitializationException;
import me.friwi.jcefmaven.EnumProgress;
import me.friwi.jcefmaven.IProgressHandler;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;
import me.friwi.jcefmaven.impl.step.init.CefInitializer;
import org.cef.CefApp;
import org.cef.CefBrowserSettings;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefMessageRouter.CefMessageRouterConfig;
import org.cef.browser.CefRequestContext;
import org.cef.browser.CraftronOsrBrowser;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.cef.handler.CefRequestContextHandlerAdapter;
import org.cef.handler.CefRequestHandlerAdapter;
import org.cef.network.CefRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

/**
 * Production {@link BrowserEngine} powered by JCEF ({@code me.friwi:jcefmaven}).
 * Downloads platform-matched Chromium/CEF natives asynchronously into {@code .minecraft/craftron/jcef-bundle/}
 * on first launch, then manages off-screen {@link BrowserSurface} instances safely.
 */
public final class JcefBrowserEngine implements BrowserEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron/JCEF");
    /** Must stay well below the 15 s after which Minecraft's ClientShutdownWatchdog fires. */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;
    /** The part of {@link #SHUTDOWN_TIMEOUT_SECONDS} that pages get to close before Chromium is disposed anyway. */
    private static final long PAGE_CLOSE_TIMEOUT_MILLIS = 3_000L;

    private final AtomicBoolean startTriggered = new AtomicBoolean(false);
    private final Set<JcefBrowserSurface> activeSurfaces = ConcurrentHashMap.newKeySet();
    private final Set<CefBrowser> internalWorkers = ConcurrentHashMap.newKeySet();
    /** One per native page, from its creation until Chromium has closed it, which is later than its surface. */
    private final Set<CompletableFuture<Void>> openPages = ConcurrentHashMap.newKeySet();
    private final ExecutorService initExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Craftron-JCEF-Init");
        t.setDaemon(true);
        return t;
    });

    private volatile BrowserStatus status = BrowserStatus.UNINITIALIZED;
    private volatile float downloadProgress = 0.0f;
    private volatile String statusMessage = "Idle";
    private volatile BrowserConfig activeConfig;
    private volatile LocalStreamBridge localBridge;
    /** Held until the process ends, because Chromium may outlive a {@link #shutdown()} that timed out. */
    private volatile ProfileDirectory profileDirectory;
    private volatile CefApp cefApp;
    private volatile CefClient cefClient;
    private volatile NavigationFilter navigationFilter = (url, mainFrame) -> true;
    private final CountDownLatch terminated = new CountDownLatch(1);

    public JcefBrowserEngine() {
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "Craftron-JCEF-Shutdown"));
    }

    @Override
    public void startAsync(BrowserConfig config, ProgressListener listener) {
        if (!startTriggered.compareAndSet(false, true)) {
            return;
        }
        this.activeConfig = config;
        updateState(BrowserStatus.DOWNLOADING, 0.0f, "Checking Chromium runtime...", listener);

        initExecutor.submit(() -> {
            try {
                Path installDir = config.customCefBundlePath().orElse(config.installDirectory());
                Files.createDirectories(installDir);
                ProfileDirectory profile = ProfileDirectory.claim(config.cacheDirectory());
                this.profileDirectory = profile;
                if (!profile.path().equals(config.cacheDirectory())) {
                    LOGGER.info("Another game uses this game directory; using the browser profile {}", profile.path());
                }

                CefAppBuilder builder = new CefAppBuilder();
                builder.setInstallDir(installDir.toFile());
                if (config.customCefBundlePath().isPresent()) {
                    builder.setSkipInstallation(true);
                    LOGGER.info("Using custom CEF bundle directory: {}", installDir);
                }

                IProgressHandler progressHandler = (state, percent) -> {
                    float normalized = percent < 0 ? Math.max(0.05f, downloadProgress) : Math.max(0f, Math.min(1f, percent / 100.0f));
                    BrowserStatus mapped = (state == EnumProgress.INITIALIZING || state == EnumProgress.INITIALIZED)
                            ? BrowserStatus.INITIALIZING
                            : BrowserStatus.DOWNLOADING;
                    String msg = switch (state) {
                        case LOCATING -> "Locating Chromium package...";
                        case DOWNLOADING -> String.format("Downloading Chromium (%.0f%%)", normalized * 100f);
                        case EXTRACTING -> String.format("Extracting Chromium (%.0f%%)", normalized * 100f);
                        case INSTALL -> "Installing Chromium natives...";
                        case INITIALIZING -> "Starting Chromium engine...";
                        case INITIALIZED -> "Chromium ready";
                    };
                    updateState(mapped, normalized, msg, listener);
                };
                builder.setProgressHandler(progressHandler);

                CefSettings settings = builder.getCefSettings();
                settings.windowless_rendering_enabled = true;
                settings.root_cache_path = profile.path().toAbsolutePath().toString();
                settings.cache_path = profile.path().resolve("profile").toAbsolutePath().toString();
                settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_WARNING;
                if (!config.userAgent().isBlank()) {
                    settings.user_agent = config.userAgent();
                }

                // Stable OSR switches across Windows 10/11, Linux, and macOS.
                // --no-first-run: on Linux, Chromium asks to accept its terms when a profile is new. CEF's message pump
                // closes that dialog at once, which counts as a refusal and ends the start with exit code 28.
                builder.addJcefArgs(
                        "--no-first-run",
                        "--autoplay-policy=no-user-gesture-required",
                        "--disable-gpu-shader-disk-cache",
                        "--disable-background-timer-throttling",
                        "--disable-renderer-backgrounding",
                        "--disable-backgrounding-occluded-windows"
                );

                builder.setAppHandler(new MavenCefAppHandlerAdapter() {
                    @Override
                    public void stateHasChanged(CefApp.CefAppState state) {
                        LOGGER.debug("CEF App state changed -> {}", state);
                        if (state == CefApp.CefAppState.TERMINATED) {
                            status = BrowserStatus.SHUTDOWN;
                            terminated.countDown();
                        }
                    }
                });

                // Not builder.build(): it also adds a shutdown hook that disposes Chromium on a thread of its own,
                // which can deadlock while pages close (see disposeAfterPages). Our own hook does it instead.
                builder.install();
                progressHandler.handleProgress(EnumProgress.INITIALIZING, EnumProgress.NO_ESTIMATION);
                CefApp app = CefInitializer.initialize(installDir.toFile(), builder.getJcefArgs(), settings);
                CefClient client = app.createClient();
                requireInitialized(CefApp.getState(), profile.path());
                client.addLifeSpanHandler(new LifeSpanHandler());
                client.addDisplayHandler(new AddressHandler());
                client.addRequestHandler(new NavigationHandler());
                client.addMessageRouter(CefMessageRouter.create(
                        new CefMessageRouterConfig(PageSyncScript.QUERY_FUNCTION, PageSyncScript.QUERY_CANCEL_FUNCTION),
                        new PageMessageHandler()
                ));

                this.cefApp = app;
                this.cefClient = client;
                updateState(BrowserStatus.READY, 1.0f, "Chromium ready", listener);
                LOGGER.info("Craftron Chromium engine initialized successfully.");
            } catch (Throwable t) {
                LOGGER.error("Failed to initialize Craftron Chromium engine", t);
                updateState(BrowserStatus.FAILED, 0.0f, t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(), listener);
            }
        });
    }

    /**
     * {@link CefApp#createClient()} blocks until the native start has finished, but returns a client even if it
     * failed. The only trace of the failure is the {@link CefApp} state.
     */
    static void requireInitialized(CefApp.CefAppState state, Path profilePath) throws CefInitializationException {
        if (state == CefApp.CefAppState.INITIALIZED) {
            return;
        }
        LOGGER.error("Chromium did not start (CEF state {}). This system may lack a display or libraries Chromium needs, "
                + "or another process may be using the browser profile {}. Chromium writes the exact reason to the "
                + "console or its own debug log.", state, profilePath);
        throw new CefInitializationException("Chromium failed to start, see the game log");
    }

    private void updateState(BrowserStatus newStatus, float progress, String message, ProgressListener listener) {
        this.status = newStatus;
        this.downloadProgress = progress;
        this.statusMessage = message;
        if (listener != null) {
            try {
                listener.onProgress(newStatus, progress, message);
            } catch (Throwable ignored) {
                // Listener exceptions must never abort browser bootstrap
            }
        }
    }

    @Override
    public BrowserStatus status() {
        return status;
    }

    @Override
    public float downloadProgress() {
        return downloadProgress;
    }

    @Override
    public String statusMessage() {
        return statusMessage;
    }

    @Override
    public BrowserSurface createSurface(String initialUrl, int width, int height) {
        return createSurfaceInternal(initialUrl, width, height, null);
    }

    @Override
    public BrowserSurface createIsolatedHostSurface(String initialUrl, int width, int height) {
        // Ephemeral blank request context: Mode B hosted pages never share the host player's personal profile/cookies.
        CefRequestContext isolated = CefRequestContext.createContext(new CefRequestContextHandlerAdapter() {});
        return createSurfaceInternal(initialUrl, width, height, isolated);
    }

    private BrowserSurface createSurfaceInternal(String initialUrl, int width, int height, CefRequestContext context) {
        if (status != BrowserStatus.READY || cefClient == null) {
            throw new IllegalStateException("Chromium engine is not ready (status=" + status + ")");
        }
        String safeUrl = UrlSanitizer.sanitize(initialUrl);
        int clampedW = Math.max(64, Math.min(3840, width));
        int clampedH = Math.max(64, Math.min(2160, height));
        int fps = activeConfig != null ? activeConfig.targetFps() : BrowserConfig.DEFAULT_FPS;

        BrowserFrameBuffer frameBuffer = new BrowserFrameBuffer(clampedW, clampedH);
        CefBrowserSettings browserSettings = new CefBrowserSettings();
        browserSettings.windowless_frame_rate = fps;

        CraftronOsrBrowser osrBrowser = new CraftronOsrBrowser(
                cefClient, safeUrl, context, browserSettings, clampedW, clampedH, frameBuffer
        );
        JcefBrowserSurface surface = new JcefBrowserSurface(
                osrBrowser, frameBuffer, safeUrl, fps, activeSurfaces::remove);
        activeSurfaces.add(surface);
        osrBrowser.setPageListener(surface);
        CompletableFuture<Void> nativeClosed = osrBrowser.nativeClosed();
        openPages.add(nativeClosed);
        nativeClosed.thenRun(() -> openPages.remove(nativeClosed));
        osrBrowser.createImmediately();
        return surface;
    }

    private synchronized LocalStreamBridge ensureLocalBridge() {
        if (localBridge == null) {
            try {
                LocalStreamBridge bridge = new LocalStreamBridge();
                bridge.registerHttp("encoder", LocalStreamBridge.loadResource("encoder.html"));
                bridge.registerHttp("viewer", LocalStreamBridge.loadResource("viewer.html"));
                localBridge = bridge;
            } catch (IOException e) {
                throw new IllegalStateException("Failed to start local Mode B WebCodecs bridge", e);
            }
        }
        return localBridge;
    }

    CraftronOsrBrowser openInternalWorker(String loopbackUrl) {
        if (status != BrowserStatus.READY || cefClient == null) {
            throw new IllegalStateException("Chromium engine is not ready (status=" + status + ")");
        }
        BrowserFrameBuffer dummy = new BrowserFrameBuffer(64, 64);
        CefBrowserSettings settings = new CefBrowserSettings();
        settings.windowless_frame_rate = 1;
        CraftronOsrBrowser worker = new CraftronOsrBrowser(cefClient, loopbackUrl, null, settings, 64, 64, dummy);
        internalWorkers.add(worker);
        CompletableFuture<Void> nativeClosed = worker.nativeClosed();
        openPages.add(nativeClosed);
        nativeClosed.thenRun(() -> {
            openPages.remove(nativeClosed);
            internalWorkers.remove(worker);
        });
        worker.createImmediately();
        return worker;
    }

    void closeInternalWorker(CraftronOsrBrowser worker) {
        if (worker != null) {
            try {
                worker.closeForGood();
            } catch (Throwable ignored) {
                // Best-effort cleanup
            }
        }
    }

    @Override
    public HostStreamHandle startHostStream(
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
        if (!(hostSurface instanceof JcefBrowserSurface jcefSurface)) {
            throw new IllegalArgumentException("Host stream requires a JcefBrowserSurface");
        }
        LocalStreamBridge bridge = ensureLocalBridge();
        return new HostStreamPublisher(
                jcefSurface, bridge, this, relayHost, relayPort, screenKey, hostEpoch, authToken,
                width, height, fps, bitrateKbps, onDisconnected
        );
    }

    @Override
    public BrowserSurface createViewerStreamSurface(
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
        LocalStreamBridge bridge = ensureLocalBridge();
        return new ViewerStreamSurface(
                bridge, this, relayHost, relayPort, screenKey, hostEpoch, authToken, width, height,
                inputSink, onStreamEnded
        );
    }

    @Override
    public void setNavigationFilter(NavigationFilter filter) {
        this.navigationFilter = filter;
    }

    private final class AddressHandler extends CefDisplayHandlerAdapter {
        @Override
        public void onAddressChange(CefBrowser browser, CefFrame frame, String url) {
            if (frame.isMain() && browser instanceof CraftronOsrBrowser osrBrowser && osrBrowser.pageListener() != null) {
                osrBrowser.pageListener().onAddressChange(url);
            }
        }

        @Override
        public boolean onConsoleMessage(
                CefBrowser browser, CefSettings.LogSeverity level, String message, String source, int line
        ) {
            if (internalWorkers.contains(browser)) {
                LOGGER.warn("[Mode B Worker Console] {}:{} ({}): {}", source, line, level, message);
            }
            return false;
        }
    }

    private static final class PageMessageHandler extends CefMessageRouterHandlerAdapter {
        @Override
        public boolean onQuery(
                CefBrowser browser, CefFrame frame, long queryId, String request, boolean persistent, CefQueryCallback callback
        ) {
            if (browser instanceof CraftronOsrBrowser osrBrowser && osrBrowser.pageListener() != null) {
                osrBrowser.pageListener().onPageMessage(frame.getIdentifier(), frame.isMain(), request);
            }
            callback.success("");
            return true;
        }
    }

    private final class NavigationHandler extends CefRequestHandlerAdapter {
        @Override
        public boolean onBeforeBrowse(
                CefBrowser browser, CefFrame frame, CefRequest request, boolean userGesture, boolean isRedirect
        ) {
            LocalStreamBridge bridge = localBridge;
            if (bridge != null && internalWorkers.contains(browser)
                    && request.getURL() != null && request.getURL().startsWith(bridge.baseUrl())) {
                return false; // Allow internal token-gated encoder/decoder workers only
            }
            NavigationFilter filter = navigationFilter;
            try {
                return !filter.allows(request.getURL(), frame.isMain());
            } catch (RuntimeException e) {
                LOGGER.error("Navigation filter failed, blocking the page", e);
                return true;
            }
        }
    }

    private static final class LifeSpanHandler extends CefLifeSpanHandlerAdapter {
        private final AtomicInteger liveBrowsers = new AtomicInteger();

        @Override
        public void onBeforeClose(CefBrowser browser) {
            LOGGER.info("Chromium page closed ({} live)", liveBrowsers.decrementAndGet());
        }

        @Override
        public void onAfterCreated(CefBrowser browser) {
            LOGGER.info("Chromium page opened ({} live)", liveBrowsers.incrementAndGet());
            if (browser instanceof CraftronOsrBrowser osrBrowser) {
                osrBrowser.onNativeCreated();
            }
        }
    }

    @Override
    public synchronized void shutdown() {
        if (status == BrowserStatus.SHUTDOWN) {
            return;
        }
        status = BrowserStatus.SHUTDOWN;
        statusMessage = "Shutdown";

        for (JcefBrowserSurface surface : activeSurfaces) {
            surface.close();
        }
        activeSurfaces.clear();

        for (CefBrowser worker : internalWorkers) {
            if (worker instanceof CraftronOsrBrowser osr) {
                osr.closeForGood();
            }
        }
        internalWorkers.clear();

        if (localBridge != null) {
            localBridge.close();
            localBridge = null;
        }

        CefApp appToDispose = this.cefApp;
        this.cefClient = null;
        this.cefApp = null;

        // CefApp only terminates once every browser has closed. Waiting for it (bounded) matters: until then
        // JCEF keeps the AWT event thread, and with it the whole game process, alive.
        if (appToDispose != null) {
            disposeAfterPages(openPages, PAGE_CLOSE_TIMEOUT_MILLIS, appToDispose::dispose);
            try {
                if (!terminated.await(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    LOGGER.warn("Chromium did not terminate within {} s", SHUTDOWN_TIMEOUT_SECONDS);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        initExecutor.shutdownNow();
    }

    /**
     * Runs {@code dispose} on the AWT event thread as soon as all pages have closed, or after the timeout.
     *
     * <p>Never call {@link CefApp#dispose()} on another thread: it locks the {@link CefApp} and then the browser map of
     * each {@link CefClient}, while a closing page makes the client lock its map and then the {@link CefApp}. JCEF
     * handles closing pages on the AWT event thread, so events there cannot run into each other. Waiting for the pages
     * alone does not help, because the client takes its locks only after it has reported the page as closed.
     */
    static CompletableFuture<Void> disposeAfterPages(
            Collection<CompletableFuture<Void>> pages, long timeoutMillis, Runnable dispose
    ) {
        return CompletableFuture.allOf(pages.toArray(CompletableFuture[]::new))
                .completeOnTimeout(null, timeoutMillis, TimeUnit.MILLISECONDS)
                .thenRunAsync(dispose, SwingUtilities::invokeLater)
                .exceptionally(t -> {
                    LOGGER.warn("Failed to dispose Chromium", t);
                    return null;
                });
    }
}

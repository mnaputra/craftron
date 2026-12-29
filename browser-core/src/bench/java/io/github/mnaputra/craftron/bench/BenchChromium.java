package io.github.mnaputra.craftron.bench;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.jcef.BenchAccess;
import io.github.mnaputra.craftron.browser.ProfileDirectory;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.EnumProgress;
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
import org.cef.browser.CraftronOsrBrowser;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Chromium with the switches of {@code JcefBrowserEngine}, but with access to the browsers themselves, which the mod
 * keeps to itself.
 */
final class BenchChromium implements AutoCloseable {
    private final CefApp app;
    private final CefClient client;
    private final ProfileDirectory profile;
    private final CountDownLatch terminated = new CountDownLatch(1);
    private final Map<CefBrowser, Consumer<String>> pageMessages = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<Void>> openPages = ConcurrentHashMap.newKeySet();

    /**
     * @param bundle  holds Chromium itself; downloaded if it is empty
     * @param profile directory for the browser profile
     */
    BenchChromium(Path bundle, Path profile) throws Exception {
        Files.createDirectories(bundle);
        this.profile = ProfileDirectory.claim(profile);
        CefAppBuilder builder = new CefAppBuilder();
        builder.setInstallDir(bundle.toFile());
        builder.setProgressHandler((state, percent) -> {
            if (state == EnumProgress.DOWNLOADING && percent >= 0 && (int) percent % 10 == 0) {
                System.out.printf("Downloading Chromium: %.0f%%%n", percent);
            }
        });
        CefSettings settings = builder.getCefSettings();
        settings.windowless_rendering_enabled = true;
        settings.root_cache_path = this.profile.path().toAbsolutePath().toString();
        settings.cache_path = this.profile.path().resolve("profile").toAbsolutePath().toString();
        settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_ERROR;
        builder.addJcefArgs(
                "--no-first-run",
                "--autoplay-policy=no-user-gesture-required",
                "--disable-gpu-shader-disk-cache",
                "--disable-background-timer-throttling",
                "--disable-renderer-backgrounding",
                "--disable-backgrounding-occluded-windows"
        );
        // Inherited by the viewer process. Linux as root, for example, needs --no-sandbox
        String extraSwitches = System.getenv("CRAFTRON_BENCH_CHROMIUM_SWITCHES");
        if (extraSwitches != null && !extraSwitches.isBlank()) {
            builder.addJcefArgs(extraSwitches.trim().split("\\s+"));
        }
        builder.setAppHandler(new MavenCefAppHandlerAdapter() {
            @Override
            public void stateHasChanged(CefApp.CefAppState state) {
                if (state == CefApp.CefAppState.TERMINATED) {
                    terminated.countDown();
                }
            }
        });
        // Not builder.build(), whose shutdown hook can deadlock, see JcefBrowserEngine
        builder.install();
        app = CefInitializer.initialize(bundle.toFile(), builder.getJcefArgs(), settings);
        client = app.createClient();
        if (CefApp.getState() != CefApp.CefAppState.INITIALIZED) {
            throw new IllegalStateException("Chromium did not start: " + CefApp.getState());
        }
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public void onAfterCreated(CefBrowser browser) {
                if (browser instanceof CraftronOsrBrowser osr) {
                    osr.onNativeCreated();
                }
            }

            @Override
            public boolean onBeforePopup(CefBrowser browser, CefFrame frame, String url, String name) {
                return true; // Blocked
            }
        });
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public boolean onConsoleMessage(
                    CefBrowser browser, CefSettings.LogSeverity level, String message, String source, int line) {
                if (message.startsWith("[bench]")) {
                    System.out.println(message);
                }
                return true;
            }
        });
        CefMessageRouter router = CefMessageRouter.create(
                new CefMessageRouterConfig("craftronQuery", "craftronQueryCancel"), new CefMessageRouterHandlerAdapter() {
                    @Override
                    public boolean onQuery(CefBrowser browser, CefFrame frame, long id, String request, boolean persistent,
                                           CefQueryCallback callback) {
                        Consumer<String> listener = pageMessages.get(browser);
                        if (listener != null) {
                            listener.accept(request);
                        }
                        callback.success("");
                        return true;
                    }
                });
        client.addMessageRouter(router);
    }

    CefApp app() {
        return app;
    }

    String version() {
        return app.getVersion().getChromeVersion();
    }

    CraftronOsrBrowser open(String url, int width, int height, int fps, BrowserFrameBuffer frameBuffer, Consumer<String> onMessage) {
        CefBrowserSettings settings = new CefBrowserSettings();
        settings.windowless_frame_rate = fps;
        CraftronOsrBrowser browser = new CraftronOsrBrowser(client, url, null, settings, width, height, frameBuffer);
        if (onMessage != null) {
            pageMessages.put(browser, onMessage);
        }
        CompletableFuture<Void> closed = browser.nativeClosed();
        openPages.add(closed);
        closed.thenRun(() -> openPages.remove(closed));
        browser.createImmediately();
        return browser;
    }

    /** A page that only runs scripts. */
    CraftronOsrBrowser openHidden(String url) {
        return open(url, 64, 64, 1, new BrowserFrameBuffer(64, 64), null);
    }

    void close(CraftronOsrBrowser browser) {
        pageMessages.remove(browser);
        browser.closeForGood();
    }

    @Override
    public void close() throws Exception {
        BenchAccess.disposeAfterPages(openPages, 3_000, app::dispose);
        terminated.await(5, TimeUnit.SECONDS);
        profile.close();
    }
}

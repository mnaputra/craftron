package io.github.mnaputra.craftron.browser;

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

    void shutdown();

    @FunctionalInterface
    interface ProgressListener {
        void onProgress(BrowserStatus status, float progress01, String message);
    }
}

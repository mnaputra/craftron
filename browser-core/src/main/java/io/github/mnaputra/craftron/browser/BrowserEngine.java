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

    /**
     * Decides about every navigation, including redirects, before anything is requested from the target.
     * Called on Chromium's thread.
     */
    void setNavigationFilter(NavigationFilter filter);

    void shutdown();

    @FunctionalInterface
    interface NavigationFilter {
        /**
         * @param mainFrame {@code false} for frames embedded in a page
         * @return whether the frame may load the URL
         */
        boolean allows(String url, boolean mainFrame);
    }

    @FunctionalInterface
    interface ProgressListener {
        void onProgress(BrowserStatus status, float progress01, String message);
    }
}

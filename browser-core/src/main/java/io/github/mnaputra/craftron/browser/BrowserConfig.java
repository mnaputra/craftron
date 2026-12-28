package io.github.mnaputra.craftron.browser;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable configuration for initializing the embedded Chromium runtime.
 */
public record BrowserConfig(
        Path installDirectory,
        Path cacheDirectory,
        int targetFps,
        Optional<Path> customCefBundlePath,
        String userAgent
) {
    public static final int DEFAULT_FPS = 30;
    public static final int MIN_FPS = 5;
    public static final int MAX_FPS = 60;

    public BrowserConfig {
        Objects.requireNonNull(installDirectory, "installDirectory");
        Objects.requireNonNull(cacheDirectory, "cacheDirectory");
        Objects.requireNonNull(customCefBundlePath, "customCefBundlePath");
        targetFps = Math.max(MIN_FPS, Math.min(MAX_FPS, targetFps));
        userAgent = (userAgent == null || userAgent.isBlank()) ? "" : userAgent;
    }

    public static BrowserConfig defaults(Path baseModDirectory) {
        Objects.requireNonNull(baseModDirectory, "baseModDirectory");
        return new BrowserConfig(
                baseModDirectory.resolve("jcef-bundle"),
                baseModDirectory.resolve("browser-cache"),
                DEFAULT_FPS,
                Optional.empty(),
                ""
        );
    }
}

package io.github.mnaputra.craftron.browser;

/**
 * Lifecycle state of the embedded Chromium runtime.
 */
public enum BrowserStatus {
    UNINITIALIZED,
    DOWNLOADING,
    INITIALIZING,
    READY,
    FAILED,
    SHUTDOWN
}

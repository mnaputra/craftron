package io.github.mnaputra.craftron.browser.jcef;

import me.friwi.jcefmaven.CefInitializationException;
import org.cef.CefApp.CefAppState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JcefBrowserEngineTest {
    private static final Path PROFILE = Path.of("browser-cache");

    @Test
    void acceptsAnInitializedChromium() {
        assertDoesNotThrow(() -> JcefBrowserEngine.requireInitialized(CefAppState.INITIALIZED, PROFILE));
    }

    @ParameterizedTest
    @EnumSource(value = CefAppState.class, mode = EnumSource.Mode.EXCLUDE, names = "INITIALIZED")
    void rejectsEveryOtherStateWithAMessage(CefAppState state) {
        CefInitializationException failure = assertThrows(CefInitializationException.class,
                () -> JcefBrowserEngine.requireInitialized(state, PROFILE));

        assertFalse(failure.getMessage().isBlank());
    }

    @Test
    void disposesOnTheEventThreadAfterTheEventThatClosedTheLastPage() throws Exception {
        CompletableFuture<Void> first = new CompletableFuture<>();
        CompletableFuture<Void> last = new CompletableFuture<>();
        AtomicBoolean onEventThread = new AtomicBoolean();
        AtomicBoolean afterCleanup = new AtomicBoolean();
        AtomicBoolean cleanedUp = new AtomicBoolean();
        CompletableFuture<Void> disposed = JcefBrowserEngine.disposeAfterPages(List.of(first, last), 60_000L, () -> {
            onEventThread.set(SwingUtilities.isEventDispatchThread());
            afterCleanup.set(cleanedUp.get());
        });

        first.complete(null);
        assertThrows(TimeoutException.class, () -> disposed.get(100, TimeUnit.MILLISECONDS));

        SwingUtilities.invokeAndWait(() -> {
            last.complete(null);
            sleep(100); // JCEF removes the page, holding its locks, after reporting it as closed
            cleanedUp.set(true);
        });
        disposed.get(10, TimeUnit.SECONDS);

        assertTrue(onEventThread.get());
        assertTrue(afterCleanup.get());
    }

    @Test
    void disposesWithoutPages() throws Exception {
        AtomicBoolean disposed = new AtomicBoolean();

        JcefBrowserEngine.disposeAfterPages(List.of(), 60_000L, () -> disposed.set(true)).get(10, TimeUnit.SECONDS);

        assertTrue(disposed.get());
    }

    @Test
    void disposesAfterTheTimeoutIfAPageNeverCloses() throws Exception {
        AtomicBoolean disposed = new AtomicBoolean();

        JcefBrowserEngine.disposeAfterPages(List.of(new CompletableFuture<>()), 50L, () -> disposed.set(true))
                .get(10, TimeUnit.SECONDS);

        assertTrue(disposed.get());
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

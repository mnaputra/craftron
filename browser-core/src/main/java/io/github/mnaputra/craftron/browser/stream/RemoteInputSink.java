package io.github.mnaputra.craftron.browser.stream;

/**
 * Callback implemented by the Minecraft client to forward a Mode B viewer's raw inputs to the server (and then host).
 */
public interface RemoteInputSink {
    void onMouseMove(int x, int y);

    void onMouseButton(int x, int y, int button, boolean down, int clickCount);

    void onMouseWheel(int x, int y, double deltaY);

    void onCharTyped(char character);

    void onKeyEvent(int awtKeyCode, int awtModifiers, boolean down);

    void onNavigateHistory(boolean forward);
}

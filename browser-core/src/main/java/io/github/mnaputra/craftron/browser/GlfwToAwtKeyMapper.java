package io.github.mnaputra.craftron.browser;

import java.awt.event.KeyEvent;

/**
 * Translates GLFW key codes (used by Minecraft / LWJGL) into Java AWT {@link KeyEvent} virtual key
 * codes expected by JCEF's {@code sendKeyEvent}.
 */
public final class GlfwToAwtKeyMapper {
    private GlfwToAwtKeyMapper() {}

    public static int toAwtKeyCode(int glfwKey) {
        // ASCII letters & digits share identical codes in GLFW and AWT
        if ((glfwKey >= 'A' && glfwKey <= 'Z') || (glfwKey >= '0' && glfwKey <= '9')) {
            return glfwKey;
        }
        return switch (glfwKey) {
            case 32 -> KeyEvent.VK_SPACE;
            case 256 -> KeyEvent.VK_ESCAPE;
            case 257, 335 -> KeyEvent.VK_ENTER;
            case 258 -> KeyEvent.VK_TAB;
            case 259 -> KeyEvent.VK_BACK_SPACE;
            case 260 -> KeyEvent.VK_INSERT;
            case 261 -> KeyEvent.VK_DELETE;
            case 262 -> KeyEvent.VK_RIGHT;
            case 263 -> KeyEvent.VK_LEFT;
            case 264 -> KeyEvent.VK_DOWN;
            case 265 -> KeyEvent.VK_UP;
            case 266 -> KeyEvent.VK_PAGE_UP;
            case 267 -> KeyEvent.VK_PAGE_DOWN;
            case 268 -> KeyEvent.VK_HOME;
            case 269 -> KeyEvent.VK_END;
            case 340, 344 -> KeyEvent.VK_SHIFT;
            case 341, 345 -> KeyEvent.VK_CONTROL;
            case 342, 346 -> KeyEvent.VK_ALT;
            case 45 -> KeyEvent.VK_MINUS;
            case 61 -> KeyEvent.VK_EQUALS;
            case 47 -> KeyEvent.VK_SLASH;
            case 46 -> KeyEvent.VK_PERIOD;
            case 44 -> KeyEvent.VK_COMMA;
            case 59 -> KeyEvent.VK_SEMICOLON;
            default -> KeyEvent.VK_UNDEFINED;
        };
    }

    public static int toAwtModifiers(int glfwMods) {
        int awt = 0;
        if ((glfwMods & 1) != 0) awt |= KeyEvent.SHIFT_DOWN_MASK;
        if ((glfwMods & 2) != 0) awt |= KeyEvent.CTRL_DOWN_MASK;
        if ((glfwMods & 4) != 0) awt |= KeyEvent.ALT_DOWN_MASK;
        return awt;
    }
}

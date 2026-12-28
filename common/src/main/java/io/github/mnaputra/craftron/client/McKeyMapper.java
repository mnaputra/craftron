package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

/**
 * Translates Minecraft 26.4.1's {@link InputConstants} (SDL3 scancodes) and {@link KeyEvent}
 * modifier flags into standard Java AWT {@link java.awt.event.KeyEvent} codes expected by JCEF.
 */
public final class McKeyMapper {
    private McKeyMapper() {}

    public static int toAwtKeyCode(int mcKey) {
        // Letters A..Z (InputConstants.KEY_A = 4 .. KEY_Z = 29)
        if (mcKey >= InputConstants.KEY_A && mcKey <= InputConstants.KEY_Z) {
            return java.awt.event.KeyEvent.VK_A + (mcKey - InputConstants.KEY_A);
        }
        // Digits 1..9 (30..38) and 0 (39)
        if (mcKey >= InputConstants.KEY_1 && mcKey <= InputConstants.KEY_9) {
            return java.awt.event.KeyEvent.VK_1 + (mcKey - InputConstants.KEY_1);
        }
        if (mcKey == InputConstants.KEY_0) {
            return java.awt.event.KeyEvent.VK_0;
        }
        return switch (mcKey) {
            case InputConstants.KEY_SPACE -> java.awt.event.KeyEvent.VK_SPACE;
            case InputConstants.KEY_ESCAPE -> java.awt.event.KeyEvent.VK_ESCAPE;
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> java.awt.event.KeyEvent.VK_ENTER;
            case InputConstants.KEY_TAB -> java.awt.event.KeyEvent.VK_TAB;
            case InputConstants.KEY_BACKSPACE -> java.awt.event.KeyEvent.VK_BACK_SPACE;
            case InputConstants.KEY_INSERT -> java.awt.event.KeyEvent.VK_INSERT;
            case InputConstants.KEY_DELETE -> java.awt.event.KeyEvent.VK_DELETE;
            case InputConstants.KEY_RIGHT -> java.awt.event.KeyEvent.VK_RIGHT;
            case InputConstants.KEY_LEFT -> java.awt.event.KeyEvent.VK_LEFT;
            case InputConstants.KEY_DOWN -> java.awt.event.KeyEvent.VK_DOWN;
            case InputConstants.KEY_UP -> java.awt.event.KeyEvent.VK_UP;
            case InputConstants.KEY_PAGEUP -> java.awt.event.KeyEvent.VK_PAGE_UP;
            case InputConstants.KEY_PAGEDOWN -> java.awt.event.KeyEvent.VK_PAGE_DOWN;
            case InputConstants.KEY_HOME -> java.awt.event.KeyEvent.VK_HOME;
            case InputConstants.KEY_END -> java.awt.event.KeyEvent.VK_END;
            case InputConstants.KEY_MINUS -> java.awt.event.KeyEvent.VK_MINUS;
            case InputConstants.KEY_EQUALS -> java.awt.event.KeyEvent.VK_EQUALS;
            case InputConstants.KEY_SLASH -> java.awt.event.KeyEvent.VK_SLASH;
            case InputConstants.KEY_PERIOD -> java.awt.event.KeyEvent.VK_PERIOD;
            case InputConstants.KEY_COMMA -> java.awt.event.KeyEvent.VK_COMMA;
            case InputConstants.KEY_SEMICOLON -> java.awt.event.KeyEvent.VK_SEMICOLON;
            default -> java.awt.event.KeyEvent.VK_UNDEFINED;
        };
    }

    public static int toAwtModifiers(KeyEvent event) {
        int mods = 0;
        if (event.hasShiftDown()) mods |= java.awt.event.KeyEvent.SHIFT_DOWN_MASK;
        if (event.hasControlDown()) mods |= java.awt.event.KeyEvent.CTRL_DOWN_MASK;
        if (event.hasAltDown()) mods |= java.awt.event.KeyEvent.ALT_DOWN_MASK;
        return mods;
    }
}

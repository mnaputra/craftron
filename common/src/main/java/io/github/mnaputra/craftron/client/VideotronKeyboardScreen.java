package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Transparent live keyboard focus overlay (Milestone 2).
 * Keeps the 3D Videotron clearly visible in front of the player while routing every key press,
 * typed character, and scroll event straight into Chromium. Press ESC to exit.
 */
public class VideotronKeyboardScreen extends Screen {
    private static final int GLFW_KEY_ESCAPE = 256;

    private final BlockPos controllerPos;

    public VideotronKeyboardScreen(LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.keyboard.title"));
        this.controllerPos = controller.getBlockPos().immutable();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        // Slim top HUD pill only — keeps the 3D Videotron completely unobstructed
        int pillW = 310;
        int pillH = 24;
        int left = (this.width - pillW) / 2;
        int top = 12;

        graphics.fill(left, top, left + pillW, top + pillH, 0xCC0F172A);
        graphics.fill(left, top, left + pillW, top + 2, 0xFF00E5B4);
        graphics.centeredText(
                this.font,
                Component.translatable("screen.craftron.keyboard.hint"),
                this.width / 2,
                top + 8,
                0xFFE2E8F0
        );
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            surface.sendKeyEvent(event.key(), event.modifiers(), true);
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == GLFW_KEY_ESCAPE) {
            return true;
        }
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            surface.sendKeyEvent(event.key(), event.modifiers(), false);
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            String str = event.codepointAsString();
            for (int i = 0; i < str.length(); i++) {
                surface.sendCharTyped(str.charAt(i));
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            surface.sendMouseWheel(surface.frameBuffer().width() / 2, surface.frameBuffer().height() / 2, scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Unblurred transparent live keyboard focus overlay (Milestone 2 / v0.2.1 fix).
 * Activates Minecraft 26.4.1's SDL3 text input channel so all typed characters, Enter, Backspace,
 * arrows, and shortcuts go straight into Chromium while keeping the 3D Videotron crystal-clear.
 * Press ESC or click the top Exit button to close.
 */
public class VideotronKeyboardScreen extends Screen {
    private final BlockPos controllerPos;

    public VideotronKeyboardScreen(LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.keyboard.title"));
        this.controllerPos = controller.getBlockPos().immutable();
    }

    @Override
    protected void init() {
        int pillW = 310;
        int left = (this.width - pillW) / 2;
        int top = 10;

        this.addRenderableWidget(
                Button.builder(Component.literal("Exit (ESC)"), btn -> onClose())
                        .bounds(left + pillW + 6, top + 2, 68, 20)
                        .build()
        );

        // Required in Minecraft 26.4.1 (SDL3) so the window emits textInput/charTyped events
        Minecraft.getInstance().onTextInputFocusChange(this, true);
    }

    @Override
    public void removed() {
        Minecraft.getInstance().onTextInputFocusChange(this, false);
        super.removed();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        // Intentionally empty: prevents Minecraft from blurring or darkening the live 3D Videotron!
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int pillW = 310;
        int pillH = 24;
        int left = (this.width - pillW) / 2;
        int top = 10;

        graphics.fill(left, top, left + pillW, top + pillH, 0xCC0F172A);
        graphics.fill(left, top, left + pillW, top + 2, 0xFF00E5B4);
        graphics.centeredText(
                this.font,
                Component.translatable("screen.craftron.keyboard.hint"),
                left + pillW / 2,
                top + 8,
                0xFFE2E8F0
        );

        super.extractRenderState(graphics);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            onClose();
            return true;
        }
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            int awtKey = McKeyMapper.toAwtKeyCode(event.key());
            int awtMods = McKeyMapper.toAwtModifiers(event);
            if (awtKey != java.awt.event.KeyEvent.VK_UNDEFINED) {
                VideotronClientManager.getInstance().notePlayerAction(controllerPos);
                surface.sendKeyEvent(awtKey, awtMods, true);
            }
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.isEscape()) {
            return true;
        }
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            int awtKey = McKeyMapper.toAwtKeyCode(event.key());
            int awtMods = McKeyMapper.toAwtModifiers(event);
            if (awtKey != java.awt.event.KeyEvent.VK_UNDEFINED) {
                surface.sendKeyEvent(awtKey, awtMods, false);
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            VideotronClientManager.getInstance().notePlayerAction(controllerPos);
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
            VideotronClientManager.getInstance().notePlayerWheel(controllerPos);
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

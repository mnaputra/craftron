package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Full Videotron Remote Control GUI (Milestone 2):
 * Navigation bar (Back / Forward / Reload / Home), URL entry, Resolution, Brightness/Contrast,
 * LED Dot-Matrix Grid Style, Power toggle, and direct Keyboard Input Mode launcher.
 */
public class VideotronControlScreen extends Screen {
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 216;

    private final LedPanelBlockEntity controller;
    private final BlockPos controllerPos;
    private final int screenWidthBlocks;
    private final int screenHeightBlocks;

    private String currentUrl;
    private VideotronResolution selectedResolution;
    private VideotronBrightness selectedBrightness;
    private LedPixelStyle selectedPixelStyle;
    private boolean powered;

    private EditBox urlBox;

    public VideotronControlScreen(LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.videotron.title"));
        this.controller = controller;
        this.controllerPos = controller.getBlockPos();
        this.screenWidthBlocks = controller.getScreenWidth();
        this.screenHeightBlocks = controller.getScreenHeight();

        BrowserSurface live = VideotronClientManager.getInstance().getSurface(controllerPos);
        this.currentUrl = (live != null && live.currentUrl() != null && !live.currentUrl().isBlank())
                ? live.currentUrl()
                : controller.getUrl();
        this.selectedResolution = controller.getResolution();
        this.selectedBrightness = controller.getBrightness();
        this.selectedPixelStyle = controller.getPixelStyle();
        this.powered = controller.isPowered();
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;
        int innerW = PANEL_WIDTH - 28;
        int halfW = (innerW - 6) / 2;

        // Row 1: Navigation Toolbar (Back, Forward, Reload, Home, Keyboard Mode)
        int navY = top + 28;
        int smallW = 54;
        int kbW = innerW - (smallW * 4) - 16;

        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.back"), btn -> {
                            BrowserSurface s = VideotronClientManager.getInstance().getSurface(controllerPos);
                            if (s != null) s.goBack();
                        })
                        .bounds(left + 14, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.forward"), btn -> {
                            BrowserSurface s = VideotronClientManager.getInstance().getSurface(controllerPos);
                            if (s != null) s.goForward();
                        })
                        .bounds(left + 14 + smallW + 4, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.reload"), btn -> applyAndClose(true))
                        .bounds(left + 14 + (smallW + 4) * 2, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.home"), btn -> {
                            this.urlBox.setValue(UrlSanitizer.DEFAULT_URL);
                            applyAndClose(false);
                        })
                        .bounds(left + 14 + (smallW + 4) * 3, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.keyboard"), btn ->
                                CraftronClientHooks.openKeyboardScreen(controllerPos))
                        .bounds(left + 14 + (smallW + 4) * 4, navY, kbW, 20)
                        .build()
        );

        // Row 2: URL Input
        this.urlBox = new EditBox(
                this.font,
                left + 14,
                top + 64,
                innerW,
                20,
                Component.translatable("screen.craftron.videotron.url")
        );
        this.urlBox.setMaxLength(UrlSanitizer.MAX_URL_LENGTH);
        this.urlBox.setValue(this.currentUrl);
        this.addRenderableWidget(this.urlBox);
        this.setInitialFocus(this.urlBox);

        // Row 3: Resolution + Power
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedResolution.label()), btn -> {
                            this.selectedResolution = this.selectedResolution.next();
                            btn.setMessage(Component.literal(selectedResolution.label()));
                        })
                        .bounds(left + 14, top + 94, halfW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(powerLabel(), btn -> {
                            this.powered = !this.powered;
                            btn.setMessage(powerLabel());
                        })
                        .bounds(left + 20 + halfW, top + 94, halfW, 20)
                        .build()
        );

        // Row 4: Brightness/Contrast + LED Dot-Matrix Pixel Style
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedBrightness.label()), btn -> {
                            this.selectedBrightness = this.selectedBrightness.next();
                            btn.setMessage(Component.literal(selectedBrightness.label()));
                        })
                        .bounds(left + 14, top + 122, halfW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedPixelStyle.label()), btn -> {
                            this.selectedPixelStyle = this.selectedPixelStyle.next();
                            btn.setMessage(Component.literal(selectedPixelStyle.label()));
                        })
                        .bounds(left + 20 + halfW, top + 122, halfW, 20)
                        .build()
        );

        // Row 5: Apply & Sync (full width primary CTA)
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.apply"), btn -> applyAndClose(false))
                        .bounds(left + 14, top + 154, innerW, 22)
                        .build()
        );
    }

    private Component powerLabel() {
        return Component.translatable(powered ? "screen.craftron.videotron.power_on" : "screen.craftron.videotron.power_off");
    }

    private void applyAndClose(boolean triggerReload) {
        String safeUrl = UrlSanitizer.sanitize(this.urlBox.getValue());
        CraftronServices.PLATFORM.sendToServer(new UpdateVideotronPayload(
                controllerPos,
                safeUrl,
                selectedResolution.ordinal(),
                selectedBrightness.ordinal(),
                selectedPixelStyle.ordinal(),
                powered,
                triggerReload
        ));
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE60F172A);
        graphics.fill(left, top, left + PANEL_WIDTH, top + 2, 0xFF00E5B4);

        graphics.centeredText(this.font, this.title, this.width / 2, top + 10, 0xFFF8FAFC);
        graphics.text(this.font, Component.translatable("screen.craftron.videotron.url"), left + 14, top + 53, 0xFF94A3B8);

        BrowserEngine engine = VideotronClientManager.getInstance().engine();
        Component statusText = Component.translatable(
                "screen.craftron.videotron.status",
                engine.statusMessage(),
                screenWidthBlocks,
                screenHeightBlocks
        );
        graphics.centeredText(this.font, statusText, this.width / 2, top + 186, 0xFF38BDF8);
        graphics.centeredText(
                this.font,
                Component.translatable("screen.craftron.videotron.tip"),
                this.width / 2,
                top + 200,
                0xFF94A3B8
        );

        super.extractRenderState(graphics);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

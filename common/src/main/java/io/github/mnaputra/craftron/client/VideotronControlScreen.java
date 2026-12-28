package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * In-game Videotron control GUI for editing URL, resolution preset, power state, and reloading.
 */
public class VideotronControlScreen extends Screen {
    private static final int PANEL_WIDTH = 320;
    private static final int PANEL_HEIGHT = 156;

    private final BlockPos controllerPos;
    private final int screenWidthBlocks;
    private final int screenHeightBlocks;

    private String currentUrl;
    private VideotronResolution selectedResolution;
    private boolean powered;

    private EditBox urlBox;
    private Button resolutionButton;
    private Button powerButton;

    public VideotronControlScreen(LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.videotron.title"));
        this.controllerPos = controller.getBlockPos();
        this.screenWidthBlocks = controller.getScreenWidth();
        this.screenHeightBlocks = controller.getScreenHeight();
        this.currentUrl = controller.getUrl();
        this.selectedResolution = controller.getResolution();
        this.powered = controller.isPowered();
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        this.urlBox = new EditBox(
                this.font,
                left + 14,
                top + 38,
                PANEL_WIDTH - 28,
                20,
                Component.translatable("screen.craftron.videotron.url")
        );
        this.urlBox.setMaxLength(UrlSanitizer.MAX_URL_LENGTH);
        this.urlBox.setValue(this.currentUrl);
        this.addRenderableWidget(this.urlBox);
        this.setInitialFocus(this.urlBox);

        int halfW = (PANEL_WIDTH - 34) / 2;
        this.resolutionButton = this.addRenderableWidget(
                Button.builder(resolutionLabel(), btn -> {
                            this.selectedResolution = this.selectedResolution.next();
                            btn.setMessage(resolutionLabel());
                        })
                        .bounds(left + 14, top + 68, halfW, 20)
                        .build()
        );

        this.powerButton = this.addRenderableWidget(
                Button.builder(powerLabel(), btn -> {
                            this.powered = !this.powered;
                            btn.setMessage(powerLabel());
                        })
                        .bounds(left + 20 + halfW, top + 68, halfW, 20)
                        .build()
        );

        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.apply"), btn -> applyAndClose(false))
                        .bounds(left + 14, top + 98, halfW, 20)
                        .build()
        );

        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.reload"), btn -> applyAndClose(true))
                        .bounds(left + 20 + halfW, top + 98, halfW, 20)
                        .build()
        );
    }

    private Component resolutionLabel() {
        return Component.literal(selectedResolution.label());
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
                powered,
                triggerReload
        ));
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        // Clean translucent dark backdrop card
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE0111827);
        graphics.fill(left, top, left + PANEL_WIDTH, top + 2, 0xFF00E5B4);

        graphics.centeredText(this.font, this.title, this.width / 2, top + 10, 0xFFF8FAFC);
        graphics.text(this.font, Component.translatable("screen.craftron.videotron.url"), left + 14, top + 26, 0xFF94A3B8);

        BrowserEngine engine = VideotronClientManager.getInstance().engine();
        Component statusText = Component.translatable(
                "screen.craftron.videotron.status",
                engine.statusMessage(),
                screenWidthBlocks,
                screenHeightBlocks
        );
        graphics.centeredText(this.font, statusText, this.width / 2, top + 132, 0xFF38BDF8);

        super.extractRenderState(graphics);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

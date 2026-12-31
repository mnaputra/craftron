package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.network.StreamActionPayload;
import io.github.mnaputra.craftron.network.SyncStreamSessionPayload;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.stream.StreamQuality;
import io.github.mnaputra.craftron.stream.SyncMode;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Full Videotron Remote Control GUI:
 * Navigation bar (Back / Forward / Reload / Home), URL entry, Resolution, Brightness/Contrast,
 * LED Dot-Matrix Grid Style, Master Volume, Mute, Power toggle, Redstone mode and presets,
 * Mode B Live Stream toggle &amp; Take/Yield Host (when enabled by server), and Keyboard Input Mode launcher.
 */
public class VideotronControlScreen extends Screen {
    private static final int PANEL_WIDTH = 340;

    private final LedPanelBlockEntity controller;
    private final BlockPos controllerPos;
    private final int screenWidthBlocks;
    private final int screenHeightBlocks;
    private final boolean modeBEnabledOnServer;
    private final boolean modeBActiveAtOpen;
    private StreamQuality selectedStreamQuality;

    private final String openedUrl;
    private String enteredUrl;
    private VideotronResolution selectedResolution;
    private VideotronBrightness selectedBrightness;
    private LedPixelStyle selectedPixelStyle;
    private boolean powered;
    private int volumePercent;
    private boolean muted;
    private RedstoneMode redstoneMode;

    private Button powerButton;

    public VideotronControlScreen(LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.videotron.title"));
        this.controller = controller;
        this.controllerPos = controller.getBlockPos();
        this.screenWidthBlocks = controller.getScreenWidth();
        this.screenHeightBlocks = controller.getScreenHeight();
        this.modeBEnabledOnServer = VideotronClientManager.getInstance().allowModeBStreaming();
        SyncStreamSessionPayload initialStream = VideotronClientManager.getInstance().streamSession(controllerPos);
        this.modeBActiveAtOpen = modeBEnabledOnServer && initialStream != null
                && initialStream.mode() == SyncMode.MODE_B_HOST_STREAM && initialStream.hostUuid() != null;
        this.selectedStreamQuality = initialStream != null ? initialStream.quality() : StreamQuality.SD_480P30;

        this.openedUrl = VideotronClientManager.getInstance().currentUrl(controller);
        this.enteredUrl = openedUrl;
        this.selectedResolution = controller.getResolution();
        this.selectedBrightness = controller.getBrightness();
        this.selectedPixelStyle = controller.getPixelStyle();
        this.powered = controller.isPowered();
        this.volumePercent = controller.getVolumePercent();
        this.muted = controller.isMuted();
        this.redstoneMode = controller.getRedstoneMode();
    }

    private int panelHeight() {
        if (!modeBEnabledOnServer) {
            return 230;
        }
        return modeBActiveAtOpen ? 278 : 256;
    }

    @Override
    protected void init() {
        int panelH = panelHeight();
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - panelH) / 2;
        int innerW = PANEL_WIDTH - 28;
        int halfW = (innerW - 6) / 2;

        // Row 1: Navigation Toolbar (Back, Forward, Reload, Home, Keyboard Mode)
        int navY = top + 22;
        int smallW = 54;
        int kbW = innerW - (smallW * 4) - 16;

        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.back"), btn ->
                                navigateHistory(BrowserSurface::goBack))
                        .bounds(left + 14, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.forward"), btn ->
                                navigateHistory(BrowserSurface::goForward))
                        .bounds(left + 14 + smallW + 4, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.reload"), btn -> applyAndClose(changedUrl(), true))
                        .bounds(left + 14 + (smallW + 4) * 2, navY, smallW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.home"), btn ->
                                applyAndClose(UrlSanitizer.DEFAULT_URL, false))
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
        EditBox urlBox = new EditBox(
                this.font,
                left + 14,
                top + 56,
                innerW,
                20,
                Component.translatable("screen.craftron.videotron.url")
        );
        urlBox.setMaxLength(UrlSanitizer.MAX_URL_LENGTH);
        urlBox.setValue(this.enteredUrl);
        urlBox.setResponder(value -> this.enteredUrl = value);
        this.addRenderableWidget(urlBox);
        this.setInitialFocus(urlBox);

        // Row 3: Resolution + Power
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedResolution.label()), btn -> {
                            this.selectedResolution = this.selectedResolution.next();
                            btn.setMessage(Component.literal(selectedResolution.label()));
                        })
                        .bounds(left + 14, top + 82, halfW, 20)
                        .build()
        );
        this.powerButton = this.addRenderableWidget(
                Button.builder(powerLabel(), btn -> {
                            this.powered = !this.powered;
                            btn.setMessage(powerLabel());
                        })
                        .bounds(left + 20 + halfW, top + 82, halfW, 20)
                        .build()
        );
        updatePowerButton();

        // Row 4: Brightness/Contrast + LED Dot-Matrix Pixel Style
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedBrightness.label()), btn -> {
                            this.selectedBrightness = this.selectedBrightness.next();
                            btn.setMessage(Component.literal(selectedBrightness.label()));
                        })
                        .bounds(left + 14, top + 104, halfW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.literal(selectedPixelStyle.label()), btn -> {
                            this.selectedPixelStyle = this.selectedPixelStyle.next();
                            btn.setMessage(Component.literal(selectedPixelStyle.label()));
                        })
                        .bounds(left + 20 + halfW, top + 104, halfW, 20)
                        .build()
        );

        // Row 5: Master Volume + Mute
        this.addRenderableWidget(new VolumeSlider(left + 14, top + 126, halfW, 20));
        this.addRenderableWidget(
                Button.builder(muteLabel(), btn -> {
                            this.muted = !this.muted;
                            btn.setMessage(muteLabel());
                        })
                        .bounds(left + 20 + halfW, top + 126, halfW, 20)
                        .build()
        );

        // Row 6: Redstone Mode + Presets
        this.addRenderableWidget(
                Button.builder(redstoneLabel(), btn -> {
                            this.redstoneMode = this.redstoneMode.next();
                            btn.setMessage(redstoneLabel());
                            updatePowerButton();
                        })
                        .bounds(left + 14, top + 148, halfW, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.presets"), btn ->
                                this.minecraft.gui.setScreen(new VideotronPresetScreen(this, controller)))
                        .bounds(left + 20 + halfW, top + 148, halfW, 20)
                        .build()
        );

        int applyY = top + 174;
        if (modeBEnabledOnServer) {
            SyncStreamSessionPayload stream = VideotronClientManager.getInstance().streamSession(controllerPos);
            boolean modeBActive = stream != null && stream.mode() == SyncMode.MODE_B_HOST_STREAM;
            UUID self = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
            boolean isHost = modeBActive && Objects.equals(self, stream.hostUuid());
            int epoch = stream != null ? stream.hostEpoch() : 0;

            this.addRenderableWidget(
                    Button.builder(modeLabel(modeBActive), btn -> {
                                StreamActionPayload.Action action = modeBActive
                                        ? StreamActionPayload.Action.DISABLE_MODE_B
                                        : StreamActionPayload.Action.ENABLE_MODE_B;
                                CraftronServices.PLATFORM.sendToServer(new StreamActionPayload(controllerPos, action, epoch));
                                onClose();
                            })
                            .bounds(left + 14, top + 170, modeBActive ? halfW : innerW, 20)
                            .tooltip(Tooltip.create(Component.translatable("screen.craftron.videotron.mode_b_tooltip")))
                            .build()
            );
            if (modeBActive) {
                this.addRenderableWidget(
                        Button.builder(Component.translatable(isHost
                                        ? "screen.craftron.videotron.yield_host"
                                        : "screen.craftron.videotron.take_host"), btn -> {
                                    StreamActionPayload.Action action = isHost
                                            ? StreamActionPayload.Action.YIELD_HOST
                                            : StreamActionPayload.Action.TAKE_HOST;
                                    CraftronServices.PLATFORM.sendToServer(new StreamActionPayload(controllerPos, action, epoch));
                                    onClose();
                                })
                                .bounds(left + 20 + halfW, top + 170, halfW, 20)
                                .build()
                );
            }
            applyY = top + 196;
            if (modeBActiveAtOpen) {
                this.addRenderableWidget(
                        Button.builder(streamQualityLabel(), btn -> {
                                    this.selectedStreamQuality = this.selectedStreamQuality.next();
                                    btn.setMessage(streamQualityLabel());
                                    CraftronServices.PLATFORM.sendToServer(new StreamActionPayload(
                                            controllerPos,
                                            StreamActionPayload.Action.SET_QUALITY,
                                            this.selectedStreamQuality.ordinal()
                                    ));
                                })
                                .bounds(left + 14, top + 192, innerW, 20)
                                .build()
                );
                applyY = top + 218;
            }
        }

        // Apply & Sync (full width primary CTA)
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.videotron.apply"), btn -> applyAndClose(changedUrl(), false))
                        .bounds(left + 14, applyY, innerW, 22)
                        .build()
        );
    }

    private Component streamQualityLabel() {
        return Component.translatable("screen.craftron.videotron.stream_quality", selectedStreamQuality.label());
    }

    private static Component modeLabel(boolean modeBActive) {
        SyncMode mode = modeBActive ? SyncMode.MODE_B_HOST_STREAM : SyncMode.MODE_A_SHARED;
        return Component.translatable("screen.craftron.videotron.mode", Component.translatable(mode.translationKey()));
    }

    private void navigateHistory(Consumer<BrowserSurface> direction) {
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controllerPos);
        if (surface != null) {
            VideotronClientManager.getInstance().notePlayerAction(controllerPos);
            direction.accept(surface);
        }
    }

    private Component redstoneLabel() {
        return Component.translatable("screen.craftron.videotron.redstone", Component.translatable(redstoneMode.translationKey()));
    }

    private void updatePowerButton() {
        powerButton.active = !redstoneMode.controlsPower();
        powerButton.setTooltip(powerButton.active
                ? null
                : Tooltip.create(Component.translatable("screen.craftron.videotron.power_by_redstone")));
    }

    private Component powerLabel() {
        return Component.translatable(powered ? "screen.craftron.videotron.power_on" : "screen.craftron.videotron.power_off");
    }

    private Component muteLabel() {
        return Component.translatable(muted ? "screen.craftron.videotron.audio_muted" : "screen.craftron.videotron.audio_on");
    }

    private Component volumeLabel() {
        return Component.translatable("screen.craftron.videotron.volume", volumePercent);
    }

    private final class VolumeSlider extends AbstractSliderButton {
        private VolumeSlider(int x, int y, int width, int height) {
            super(x, y, width, height, volumeLabel(), volumePercent / (double) SpatialAudioCalculator.MAX_VOLUME_PERCENT);
        }

        @Override
        protected void updateMessage() {
            setMessage(volumeLabel());
        }

        @Override
        protected void applyValue() {
            volumePercent = (int) Math.round(this.value * SpatialAudioCalculator.MAX_VOLUME_PERCENT);
        }
    }

    /** Empty unless edited, or applying e.g. a new volume would take everyone back to an earlier page. */
    private String changedUrl() {
        return enteredUrl.equals(openedUrl) ? "" : enteredUrl;
    }

    private void applyAndClose(String url, boolean triggerReload) {
        CraftronServices.PLATFORM.sendToServer(new UpdateVideotronPayload(
                controllerPos,
                url,
                selectedResolution.ordinal(),
                selectedBrightness.ordinal(),
                selectedPixelStyle.ordinal(),
                powered,
                volumePercent,
                muted,
                redstoneMode.ordinal(),
                triggerReload
        ));
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int panelH = panelHeight();
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - panelH) / 2;

        graphics.fill(left, top, left + PANEL_WIDTH, top + panelH, 0xE60F172A);
        graphics.fill(left, top, left + PANEL_WIDTH, top + 2, 0xFF00E5B4);

        graphics.centeredText(this.font, this.title, this.width / 2, top + 8, 0xFFF8FAFC);
        graphics.text(this.font, Component.translatable("screen.craftron.videotron.url"), left + 14, top + 46, 0xFF94A3B8);

        VideotronClientManager manager = VideotronClientManager.getInstance();
        SyncStreamSessionPayload stream = manager.streamSession(controllerPos);
        Component statusText;
        int statusColor;
        if (stream != null && stream.mode() == SyncMode.MODE_B_HOST_STREAM && stream.hostUuid() != null) {
            statusText = Component.translatable(
                    "screen.craftron.videotron.stream_status",
                    stream.hostName(),
                    stream.quality().label()
            );
            statusColor = 0xFFFBBF24;
        } else {
            BrowserEngine engine = manager.engine();
            statusText = Component.translatable(
                    "screen.craftron.videotron.status",
                    engine.statusMessage(),
                    screenWidthBlocks,
                    screenHeightBlocks
            );
            statusColor = 0xFF38BDF8;
        }
        int statusY = !modeBEnabledOnServer ? top + 202 : (modeBActiveAtOpen ? top + 246 : top + 224);
        graphics.centeredText(this.font, statusText, this.width / 2, statusY, statusColor);
        graphics.centeredText(
                this.font,
                Component.translatable("screen.craftron.videotron.tip"),
                this.width / 2,
                statusY + 14,
                0xFF94A3B8
        );

        super.extractRenderState(graphics);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.network.UpdatePresetPayload;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Editor for the pages that redstone signal strengths 1 to 15 show.
 */
public class VideotronPresetScreen extends Screen {
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 200;
    private static final int ROWS = 5;
    private static final int PAGES = RedstoneMode.MAX_SIGNAL / ROWS;

    private final Screen parent;
    private final LedPanelBlockEntity controller;
    private final String[] savedUrls = new String[RedstoneMode.MAX_SIGNAL];
    private final String[] enteredUrls = new String[RedstoneMode.MAX_SIGNAL];
    private int page = 0;

    public VideotronPresetScreen(Screen parent, LedPanelBlockEntity controller) {
        super(Component.translatable("screen.craftron.presets.title"));
        this.parent = parent;
        this.controller = controller;
        for (int i = 0; i < savedUrls.length; i++) {
            savedUrls[i] = controller.getPreset(i + 1);
            enteredUrls[i] = savedUrls[i];
        }
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            int y = top + 38 + row * 23;
            EditBox urlBox = new EditBox(
                    this.font, left + 38, y, 206, 20, Component.translatable("screen.craftron.presets.url", index + 1));
            urlBox.setMaxLength(UrlSanitizer.MAX_URL_LENGTH);
            urlBox.setValue(enteredUrls[index]);
            urlBox.setResponder(value -> enteredUrls[index] = value);
            this.addRenderableWidget(urlBox);
            this.addRenderableWidget(
                    Button.builder(Component.translatable("screen.craftron.presets.use_current"), btn -> {
                                urlBox.setValue(VideotronClientManager.getInstance().currentUrl(controller));
                                urlBox.moveCursorToStart(false);
                            })
                            .bounds(left + 248, y, 78, 20)
                            .build()
            );
        }

        int buttonY = top + 162;
        this.addRenderableWidget(
                Button.builder(Component.literal("<"), btn -> showPage(page - 1))
                        .bounds(left + 14, buttonY, 24, 20)
                        .build()
        ).active = page > 0;
        this.addRenderableWidget(
                Button.builder(Component.literal(">"), btn -> showPage(page + 1))
                        .bounds(left + 42, buttonY, 24, 20)
                        .build()
        ).active = page < PAGES - 1;
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.presets.save"), btn -> saveAndClose())
                        .bounds(left + 76, buttonY, 122, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("screen.craftron.presets.cancel"), btn -> onClose())
                        .bounds(left + 204, buttonY, 122, 20)
                        .build()
        );
    }

    private void showPage(int newPage) {
        page = Math.clamp(newPage, 0, PAGES - 1);
        rebuildWidgets();
    }

    private void saveAndClose() {
        for (int i = 0; i < enteredUrls.length; i++) {
            String url = enteredUrls[i].trim();
            if (!url.equals(savedUrls[i])) {
                CraftronServices.PLATFORM.sendToServer(new UpdatePresetPayload(controller.getBlockPos(), i + 1, url));
            }
        }
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE60F172A);
        graphics.fill(left, top, left + PANEL_WIDTH, top + 2, 0xFF00E5B4);
        graphics.centeredText(this.font, this.title, this.width / 2, top + 8, 0xFFF8FAFC);
        graphics.centeredText(
                this.font, Component.translatable("screen.craftron.presets.hint"), this.width / 2, top + 22, 0xFF94A3B8);

        int active = controller.getRedstoneMode().presetFor(controller.getRedstoneSignal());
        for (int row = 0; row < ROWS; row++) {
            int number = page * ROWS + row + 1;
            int color = number == active ? 0xFF00E5B4 : 0xFFE2E8F0;
            graphics.text(this.font, Component.literal(String.valueOf(number)), left + 18, top + 44 + row * 23, color);
        }

        super.extractRenderState(graphics);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

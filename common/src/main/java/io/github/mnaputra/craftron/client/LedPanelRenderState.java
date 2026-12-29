package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.ScreenPlacement;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.resources.Identifier;

/**
 * Render state snapshot extracted per frame for {@link LedPanelBlockEntityRenderer}.
 */
public class LedPanelRenderState extends BlockEntityRenderState {
    public boolean isController;
    /** Only set for controllers. */
    public ScreenPlacement placement;
    public Identifier textureId;
    public LedPixelStyle pixelStyle = LedPixelStyle.SUBTLE;
    public boolean hasHoverCursor;
    public float hoverU;
    public float hoverV;
}

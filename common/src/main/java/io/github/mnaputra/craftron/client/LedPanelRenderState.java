package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.ScreenPlacement;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.CardinalLighting;

/**
 * Render state snapshot extracted per frame for {@link LedPanelBlockEntityRenderer}.
 */
public class LedPanelRenderState extends BlockEntityRenderState {
    public boolean isController;
    /** Only set for controllers. */
    public ScreenPlacement placement;
    /** Light in every {@link ScreenPlacement#notches() gap of the casing} from bottom to top, and one block above it. */
    public int[][] notchLight = {};
    /** Shade of the casing by direction, as in the level around it. */
    public CardinalLighting shade = CardinalLighting.DEFAULT;
    public Identifier textureId;
    public LedPixelStyle pixelStyle = LedPixelStyle.SUBTLE;
    public boolean hasHoverCursor;
    public float hoverU;
    public float hoverV;
}

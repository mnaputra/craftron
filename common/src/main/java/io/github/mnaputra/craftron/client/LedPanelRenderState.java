package io.github.mnaputra.craftron.client;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;

/**
 * Render state snapshot extracted per frame for {@link LedPanelBlockEntityRenderer}.
 */
public class LedPanelRenderState extends BlockEntityRenderState {
    public boolean isController;
    public Direction facing = Direction.NORTH;
    public int screenWidth = 1;
    public int screenHeight = 1;
    public Identifier textureId;
}

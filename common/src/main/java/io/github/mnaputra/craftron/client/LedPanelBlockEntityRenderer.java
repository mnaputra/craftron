package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.block.LedPanelMultiblockManager;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/**
 * Renders the live Chromium Videotron quad across an entire multiblock LED screen from its
 * bottom-left Controller panel across all 6 orientations (walls, floors, and ceilings).
 */
public class LedPanelBlockEntityRenderer implements BlockEntityRenderer<LedPanelBlockEntity, LedPanelRenderState> {
    private static final float SURFACE_OFFSET = 0.004f;
    private static final float BEZEL_INSET = 0.02f;

    public LedPanelBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        // Stateless renderer; GPU textures are managed by VideotronClientManager
    }

    @Override
    public LedPanelRenderState createRenderState() {
        return new LedPanelRenderState();
    }

    @Override
    public void extractRenderState(
            LedPanelBlockEntity blockEntity,
            LedPanelRenderState state,
            float partialTick,
            Vec3 cameraPos,
            ModelFeatureRenderer.CrumblingOverlay crumblingOverlay
    ) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, cameraPos, crumblingOverlay);
        state.isController = blockEntity.isController();
        state.facing = blockEntity.getFacing();
        state.screenWidth = blockEntity.getScreenWidth();
        state.screenHeight = blockEntity.getScreenHeight();
        if (state.isController) {
            state.textureId = VideotronClientManager.getInstance().prepareDisplayTexture(blockEntity);
        } else {
            state.textureId = null;
        }
    }

    @Override
    public void submit(
            LedPanelRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState cameraRenderState
    ) {
        if (!state.isController || state.textureId == null) {
            return;
        }

        FaceBasis basis = LedPanelMultiblockManager.toFaceBasis(state.facing);
        float w = state.screenWidth;
        float h = state.screenHeight;

        // Bottom-left origin in controller-local coordinates, slightly proud of the front face
        float ox = 0.5f + basis.nx * (0.5f + SURFACE_OFFSET) - basis.rx * (0.5f - BEZEL_INSET) - basis.ux * (0.5f - BEZEL_INSET);
        float oy = 0.5f + basis.ny * (0.5f + SURFACE_OFFSET) - basis.ry * (0.5f - BEZEL_INSET) - basis.uy * (0.5f - BEZEL_INSET);
        float oz = 0.5f + basis.nz * (0.5f + SURFACE_OFFSET) - basis.rz * (0.5f - BEZEL_INSET) - basis.uz * (0.5f - BEZEL_INSET);

        float spanW = Math.max(0.1f, w - BEZEL_INSET * 2f);
        float spanH = Math.max(0.1f, h - BEZEL_INSET * 2f);

        float rx = basis.rx * spanW, ry = basis.ry * spanW, rz = basis.rz * spanW;
        float ux = basis.ux * spanH, uy = basis.uy * spanH, uz = basis.uz * spanH;

        float x0 = ox,            y0 = oy,            z0 = oz;             // bottom-left  (u=0, v=1)
        float x1 = ox + rx,       y1 = oy + ry,       z1 = oz + rz;        // bottom-right (u=1, v=1)
        float x2 = ox + rx + ux,  y2 = oy + ry + uy,  z2 = oz + rz + uz;   // top-right    (u=1, v=0)
        float x3 = ox + ux,       y3 = oy + uy,       z3 = oz + uz;        // top-left     (u=0, v=0)

        submitNodeCollector.submitCustomGeometry(
                poseStack,
                RenderTypes.entitySolid(state.textureId),
                (PoseStack.Pose pose, VertexConsumer vc) -> {
                    emitVertex(vc, pose, x0, y0, z0, 0f, 1f, basis);
                    emitVertex(vc, pose, x1, y1, z1, 1f, 1f, basis);
                    emitVertex(vc, pose, x2, y2, z2, 1f, 0f, basis);
                    emitVertex(vc, pose, x3, y3, z3, 0f, 0f, basis);
                }
        );
    }

    private static void emitVertex(
            VertexConsumer vc,
            PoseStack.Pose pose,
            float x,
            float y,
            float z,
            float u,
            float v,
            FaceBasis basis
    ) {
        vc.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, basis.nx, basis.ny, basis.nz);
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}

package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.block.LedPanelMultiblockManager;
import io.github.mnaputra.craftron.client.VideotronInteractionManager.HoverTarget;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Renders the live Chromium Videotron quad across an entire multiblock LED screen from its
 * bottom-left Controller panel across all 6 orientations (walls, floors, and ceilings).
 * <ul>
 *     <li>Primary screen uses unlit emissive {@link RenderTypes#text(Identifier)} for bright, true RGB colors.</li>
 *     <li>LED dot-matrix overlay &amp; hover cursor use smooth translucent {@link RenderTypes#entityTranslucent(Identifier)}
 *     at fine pitch (64 micro-LEDs per block) so text remains crystal-sharp.</li>
 * </ul>
 */
public class LedPanelBlockEntityRenderer implements BlockEntityRenderer<LedPanelBlockEntity, LedPanelRenderState> {
    private static final float SURFACE_OFFSET = 0.004f;
    private static final float OVERLAY_OFFSET = 0.0055f;
    private static final float CURSOR_OFFSET = 0.007f;
    private static final float BEZEL_INSET = 0.015f;
    private static final float LED_TILES_PER_BLOCK = 4.0f;

    private static final Identifier LED_GRID_SUBTLE = CraftronConstants.id("textures/misc/led_grid_subtle.png");
    private static final Identifier LED_GRID_VIVID = CraftronConstants.id("textures/misc/led_grid_vivid.png");
    private static final Identifier POINTER_DOT = CraftronConstants.id("textures/misc/pointer_dot.png");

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
        state.pixelStyle = blockEntity.getPixelStyle();

        if (state.isController) {
            state.textureId = VideotronClientManager.getInstance().prepareDisplayTexture(blockEntity);
            HoverTarget hover = VideotronInteractionManager.getInstance().currentHover();
            if (hover != null && hover.controllerPos().equals(blockEntity.getBlockPos())) {
                state.hasHoverCursor = true;
                state.hoverU = (float) hover.u();
                state.hoverV = (float) hover.v();
            } else {
                state.hasHoverCursor = false;
            }
        } else {
            state.textureId = null;
            state.hasHoverCursor = false;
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
        float spanW = Math.max(0.1f, w - BEZEL_INSET * 2f);
        float spanH = Math.max(0.1f, h - BEZEL_INSET * 2f);

        // 1. Primary live Chromium screen layer (unlit full-bright emissive via RenderTypes.text)
        submitEmissiveQuad(submitNodeCollector, poseStack, state.textureId, basis, SURFACE_OFFSET, spanW, spanH);

        // 2. Smooth translucent fine-pitch SMD LED dot-matrix overlay (64 micro-LEDs/block)
        if (state.pixelStyle != LedPixelStyle.OFF) {
            Identifier gridTex = state.pixelStyle == LedPixelStyle.VIVID ? LED_GRID_VIVID : LED_GRID_SUBTLE;
            submitTranslucentQuad(
                    submitNodeCollector,
                    poseStack,
                    gridTex,
                    basis,
                    OVERLAY_OFFSET,
                    spanW,
                    spanH,
                    0f,
                    0f,
                    w * LED_TILES_PER_BLOCK,
                    h * LED_TILES_PER_BLOCK
            );
        }

        // 3. Smooth translucent live hover cursor dot when player aims at the Videotron
        if (state.hasHoverCursor) {
            submitCursorDot(submitNodeCollector, poseStack, basis, spanW, spanH, state.hoverU, state.hoverV);
        }
    }

    private static void submitEmissiveQuad(
            SubmitNodeCollector collector,
            PoseStack poseStack,
            Identifier texture,
            FaceBasis basis,
            float normalOffset,
            float spanW,
            float spanH
    ) {
        float ox = 0.5f + basis.nx * (0.5f + normalOffset) - basis.rx * (0.5f - BEZEL_INSET) - basis.ux * (0.5f - BEZEL_INSET);
        float oy = 0.5f + basis.ny * (0.5f + normalOffset) - basis.ry * (0.5f - BEZEL_INSET) - basis.uy * (0.5f - BEZEL_INSET);
        float oz = 0.5f + basis.nz * (0.5f + normalOffset) - basis.rz * (0.5f - BEZEL_INSET) - basis.uz * (0.5f - BEZEL_INSET);

        float rx = basis.rx * spanW, ry = basis.ry * spanW, rz = basis.rz * spanW;
        float ux = basis.ux * spanH, uy = basis.uy * spanH, uz = basis.uz * spanH;

        float x0 = ox,            y0 = oy,            z0 = oz;
        float x1 = ox + rx,       y1 = oy + ry,       z1 = oz + rz;
        float x2 = ox + rx + ux,  y2 = oy + ry + uy,  z2 = oz + rz + uz;
        float x3 = ox + ux,       y3 = oy + uy,       z3 = oz + uz;

        collector.submitCustomGeometry(
                poseStack,
                RenderTypes.text(texture),
                (PoseStack.Pose pose, VertexConsumer vc) -> {
                    emitTextVertex(vc, pose, x0, y0, z0, 0f, 1f);
                    emitTextVertex(vc, pose, x1, y1, z1, 1f, 1f);
                    emitTextVertex(vc, pose, x2, y2, z2, 1f, 0f);
                    emitTextVertex(vc, pose, x3, y3, z3, 0f, 0f);
                }
        );
    }

    private static void submitTranslucentQuad(
            SubmitNodeCollector collector,
            PoseStack poseStack,
            Identifier texture,
            FaceBasis basis,
            float normalOffset,
            float spanW,
            float spanH,
            float u0,
            float v0,
            float u1,
            float v1
    ) {
        float ox = 0.5f + basis.nx * (0.5f + normalOffset) - basis.rx * (0.5f - BEZEL_INSET) - basis.ux * (0.5f - BEZEL_INSET);
        float oy = 0.5f + basis.ny * (0.5f + normalOffset) - basis.ry * (0.5f - BEZEL_INSET) - basis.uy * (0.5f - BEZEL_INSET);
        float oz = 0.5f + basis.nz * (0.5f + normalOffset) - basis.rz * (0.5f - BEZEL_INSET) - basis.uz * (0.5f - BEZEL_INSET);

        float rx = basis.rx * spanW, ry = basis.ry * spanW, rz = basis.rz * spanW;
        float ux = basis.ux * spanH, uy = basis.uy * spanH, uz = basis.uz * spanH;

        float x0 = ox,            y0 = oy,            z0 = oz;
        float x1 = ox + rx,       y1 = oy + ry,       z1 = oz + rz;
        float x2 = ox + rx + ux,  y2 = oy + ry + uy,  z2 = oz + rz + uz;
        float x3 = ox + ux,       y3 = oy + uy,       z3 = oz + uz;

        collector.submitCustomGeometry(
                poseStack,
                RenderTypes.entityTranslucent(texture),
                (PoseStack.Pose pose, VertexConsumer vc) -> {
                    emitEntityVertex(vc, pose, x0, y0, z0, u0, v1, basis);
                    emitEntityVertex(vc, pose, x1, y1, z1, u1, v1, basis);
                    emitEntityVertex(vc, pose, x2, y2, z2, u1, v0, basis);
                    emitEntityVertex(vc, pose, x3, y3, z3, u0, v0, basis);
                }
        );
    }

    private static void submitCursorDot(
            SubmitNodeCollector collector,
            PoseStack poseStack,
            FaceBasis basis,
            float spanW,
            float spanH,
            float hoverU,
            float hoverV
    ) {
        float halfSize = 0.04f;
        float centerAlongR = hoverU * spanW;
        float centerAlongU = (1.0f - hoverV) * spanH;

        float ox = 0.5f + basis.nx * (0.5f + CURSOR_OFFSET) - basis.rx * (0.5f - BEZEL_INSET) - basis.ux * (0.5f - BEZEL_INSET);
        float oy = 0.5f + basis.ny * (0.5f + CURSOR_OFFSET) - basis.ry * (0.5f - BEZEL_INSET) - basis.uy * (0.5f - BEZEL_INSET);
        float oz = 0.5f + basis.nz * (0.5f + CURSOR_OFFSET) - basis.rz * (0.5f - BEZEL_INSET) - basis.uz * (0.5f - BEZEL_INSET);

        float cx = ox + basis.rx * centerAlongR + basis.ux * centerAlongU;
        float cy = oy + basis.ry * centerAlongR + basis.uy * centerAlongU;
        float cz = oz + basis.rz * centerAlongR + basis.uz * centerAlongU;

        float rx = basis.rx * halfSize, ry = basis.ry * halfSize, rz = basis.rz * halfSize;
        float ux = basis.ux * halfSize, uy = basis.uy * halfSize, uz = basis.uz * halfSize;

        collector.submitCustomGeometry(
                poseStack,
                RenderTypes.entityTranslucent(POINTER_DOT),
                (PoseStack.Pose pose, VertexConsumer vc) -> {
                    emitEntityVertex(vc, pose, cx - rx - ux, cy - ry - uy, cz - rz - uz, 0f, 1f, basis);
                    emitEntityVertex(vc, pose, cx + rx - ux, cy + ry - uy, cz + rz - uz, 1f, 1f, basis);
                    emitEntityVertex(vc, pose, cx + rx + ux, cy + ry + uy, cz + rz + uz, 1f, 0f, basis);
                    emitEntityVertex(vc, pose, cx - rx + ux, cy - ry + uy, cz - rz + uz, 0f, 0f, basis);
                }
        );
    }

    private static void emitTextVertex(
            VertexConsumer vc,
            PoseStack.Pose pose,
            float x,
            float y,
            float z,
            float u,
            float v
    ) {
        vc.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setLight(LightCoordsUtil.FULL_BRIGHT);
    }

    private static void emitEntityVertex(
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

    @Override
    public boolean shouldRender(LedPanelBlockEntity blockEntity, Vec3 cameraPos) {
        if (!blockEntity.isController()) {
            return false;
        }
        AABB bounds = blockEntity.computeWorldBounds();
        Vec3 center = bounds.getCenter();
        double maxDist = getViewDistance() + Math.max(blockEntity.getScreenWidth(), blockEntity.getScreenHeight());
        return center.closerThan(cameraPos, maxDist);
    }
}

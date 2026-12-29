package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.VideotronInteractionManager.HoverTarget;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.ScreenPlacement;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Facet;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Notch;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Vector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Renders the live Chromium Videotron across an entire multiblock LED screen from its bottom-left Controller panel:
 * one quad for flat screens in all 6 orientations (walls, floors, and ceilings), or a strip of quads along the
 * {@link ScreenPlacement} of screens that go around corners and curves.
 * <ul>
 *     <li>Primary screen uses unlit emissive {@link RenderTypes#text(Identifier)} for bright, true RGB colors.</li>
 *     <li>LED dot-matrix overlay &amp; hover cursor use smooth translucent {@link RenderTypes#entityTranslucent(Identifier)}
 *     at fine pitch (64 micro-LEDs per block) so text remains crystal-sharp.</li>
 *     <li>Casing between panels that only touch along an edge, so that the back of a bent screen is one wall. Block
 *     models cannot do this, because they do not know how the neighboring panels are shaped.</li>
 * </ul>
 */
public class LedPanelBlockEntityRenderer implements BlockEntityRenderer<LedPanelBlockEntity, LedPanelRenderState> {
    private static final double SURFACE_OFFSET = 0.004;
    private static final double OVERLAY_OFFSET = 0.0055;
    private static final double CURSOR_OFFSET = 0.007;
    private static final double CURSOR_RADIUS = 0.04;
    private static final double BEZEL_INSET = 0.015;
    private static final float LED_TILES_PER_BLOCK = 4.0f;

    private static final Identifier LED_GRID_SUBTLE = CraftronConstants.id("textures/misc/led_grid_subtle.png");
    private static final Identifier LED_GRID_VIVID = CraftronConstants.id("textures/misc/led_grid_vivid.png");
    private static final Identifier POINTER_DOT = CraftronConstants.id("textures/misc/pointer_dot.png");
    private static final SpriteId CASING_BACK = new SpriteId(TextureAtlas.LOCATION_BLOCKS, CraftronConstants.id("block/led_panel_back"));
    private static final SpriteId CASING_SIDE = new SpriteId(TextureAtlas.LOCATION_BLOCKS, CraftronConstants.id("block/led_panel_side"));

    private final SpriteGetter sprites;

    /** Keeps nothing about single screens; their GPU textures are managed by {@link VideotronClientManager}. */
    public LedPanelBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this.sprites = context.sprites();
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
        state.pixelStyle = blockEntity.getPixelStyle();

        if (state.isController) {
            state.placement = blockEntity.placement();
            extractNotchLight(blockEntity, state);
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

    private static void extractNotchLight(LedPanelBlockEntity blockEntity, LedPanelRenderState state) {
        List<Notch> notches = state.placement.notches();
        if (state.notchLight.length != notches.size()) {
            state.notchLight = new int[notches.size()][];
        }
        if (notches.isEmpty() || blockEntity.getLevel() == null) {
            return;
        }
        state.shade = blockEntity.getLevel().dimensionType().cardinalLightType().get();
        int rows = (int) state.placement.height();
        for (int i = 0; i < notches.size(); i++) {
            IntPos cell = notches.get(i).cell();
            int[] light = new int[rows + 1];
            for (int row = 0; row <= rows; row++) {
                light[row] = LightCoordsUtil.getLightCoords(
                        blockEntity.getLevel(), new BlockPos(cell.x(), cell.y() + row, cell.z()));
            }
            state.notchLight[i] = light;
        }
    }

    @Override
    public void submit(
            LedPanelRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState cameraRenderState
    ) {
        if (!state.isController) {
            return;
        }
        if (!state.placement.notches().isEmpty()) {
            submitCasing(submitNodeCollector, poseStack, state);
        }
        if (state.textureId == null) {
            return;
        }

        ScreenPlacement screen = state.placement;
        double inset = screen.closed() ? 0 : BEZEL_INSET; // A pillar has no left and right edge
        double left = inset;
        double right = screen.length() - inset;
        double bottom = BEZEL_INSET;
        double top = screen.height() - BEZEL_INSET;

        // 1. Primary live Chromium screen layer (unlit full-bright emissive via RenderTypes.text)
        submitPatch(submitNodeCollector, poseStack, state, RenderTypes.text(state.textureId), SURFACE_OFFSET,
                left, right, bottom, top, 1f, 1f, false);

        // 2. Smooth translucent fine-pitch SMD LED dot-matrix overlay (64 micro-LEDs/block)
        if (state.pixelStyle != LedPixelStyle.OFF) {
            Identifier gridTex = state.pixelStyle == LedPixelStyle.VIVID ? LED_GRID_VIVID : LED_GRID_SUBTLE;
            // Whole tiles on a pillar, so that the dots continue where its ends meet
            float tiles = screen.closed()
                    ? Math.round(screen.length() * LED_TILES_PER_BLOCK)
                    : (float) screen.length() * LED_TILES_PER_BLOCK;
            submitPatch(submitNodeCollector, poseStack, state, RenderTypes.entityTranslucent(gridTex), OVERLAY_OFFSET,
                    left, right, bottom, top, tiles, (float) screen.height() * LED_TILES_PER_BLOCK, true);
        }

        // 3. Smooth translucent live hover cursor dot when player aims at the Videotron
        if (state.hasHoverCursor) {
            double s = left + state.hoverU * (right - left);
            double t = bottom + (1.0 - state.hoverV) * (top - bottom);
            submitPatch(submitNodeCollector, poseStack, state, RenderTypes.entityTranslucent(POINTER_DOT), CURSOR_OFFSET,
                    s - CURSOR_RADIUS, s + CURSOR_RADIUS, t - CURSOR_RADIUS, t + CURSOR_RADIUS, 1f, 1f, true);
        }
    }

    /** Closes the gaps behind the screen with the same look and light as the block models beside them. */
    private void submitCasing(SubmitNodeCollector collector, PoseStack poseStack, LedPanelRenderState state) {
        TextureAtlasSprite back = sprites.get(CASING_BACK);
        TextureAtlasSprite side = sprites.get(CASING_SIDE);
        List<Notch> notches = state.placement.notches();
        int rows = (int) state.placement.height();
        Vector block = new Vector(state.blockPos.getX(), state.blockPos.getY(), state.blockPos.getZ());
        collector.submitCustomGeometry(poseStack, RenderTypes.solidMovingBlock(), (PoseStack.Pose pose, VertexConsumer vc) -> {
            for (int i = 0; i < notches.size(); i++) {
                Notch notch = notches.get(i);
                int[] light = state.notchLight[i];
                if (light == null) {
                    continue;
                }
                Vector edge = notch.edge().minus(block);
                Vector left = notch.left().minus(block);
                Vector right = notch.right().minus(block);
                float shade = (state.shade.north() + state.shade.east()) / 2;
                for (int row = 0; row < rows; row++) {
                    Vector below = new Vector(0, row, 0);
                    Vector above = new Vector(0, row + 1, 0);
                    emitCasing(vc, pose, left.plus(below), back, 0, 1, shade, light[row]);
                    emitCasing(vc, pose, right.plus(below), back, 1, 1, shade, light[row]);
                    emitCasing(vc, pose, right.plus(above), back, 1, 0, shade, light[row]);
                    emitCasing(vc, pose, left.plus(above), back, 0, 0, shade, light[row]);
                }
                Vector top = new Vector(0, rows, 0);
                emitCasing(vc, pose, left.plus(top), side, 0, 1, state.shade.up(), light[rows]);
                emitCasing(vc, pose, right.plus(top), side, 1, 1, state.shade.up(), light[rows]);
                emitCasing(vc, pose, edge.plus(top), side, 1, 0, state.shade.up(), light[rows]);
                emitCasing(vc, pose, edge.plus(top), side, 1, 0, state.shade.up(), light[rows]);
                emitCasing(vc, pose, right, side, 1, 1, state.shade.down(), light[0]);
                emitCasing(vc, pose, left, side, 0, 1, state.shade.down(), light[0]);
                emitCasing(vc, pose, edge, side, 0, 0, state.shade.down(), light[0]);
                emitCasing(vc, pose, edge, side, 0, 0, state.shade.down(), light[0]);
            }
        });
    }

    private static void emitCasing(
            VertexConsumer vc, PoseStack.Pose pose, Vector position, TextureAtlasSprite sprite, float u, float v, float shade, int light) {
        vc.addVertex(pose, (float) position.x(), (float) position.y(), (float) position.z())
                .setColor(shade, shade, shade, 1f)
                .setUv(sprite.getU(u), sprite.getV(v))
                .setLight(light);
    }

    /**
     * Draws a rectangle of the unrolled screen with one quad per piece of the surface it covers, so that it bends along.
     *
     * @param s0     left edge in blocks along the surface; the rectangle may reach beyond the ends of the screen
     * @param tilesU how many times the texture repeats horizontally
     */
    private static void submitPatch(
            SubmitNodeCollector collector,
            PoseStack poseStack,
            LedPanelRenderState state,
            RenderType renderType,
            double raised,
            double s0,
            double s1,
            double t0,
            double t1,
            float tilesU,
            float tilesV,
            boolean entityFormat
    ) {
        ScreenPlacement screen = state.placement;
        Vector block = new Vector(state.blockPos.getX(), state.blockPos.getY(), state.blockPos.getZ());
        collector.submitCustomGeometry(poseStack, renderType, (PoseStack.Pose pose, VertexConsumer vc) -> {
            List<Facet> facets = screen.facets();
            for (int i = 0; i < facets.size(); i++) {
                Facet facet = facets.get(i);
                double from = i == 0 ? s0 : Math.max(s0, facet.start());
                double to = i == facets.size() - 1 ? s1 : Math.min(s1, facet.end());
                if (from >= to) {
                    continue;
                }
                float u0 = (float) ((from - s0) / (s1 - s0)) * tilesU;
                float u1 = (float) ((to - s0) / (s1 - s0)) * tilesU;
                Vector normal = entityFormat ? facet.normal() : null;
                emitVertex(vc, pose, facet.point(from, t0, raised).minus(block), u0, tilesV, normal);
                emitVertex(vc, pose, facet.point(to, t0, raised).minus(block), u1, tilesV, normal);
                emitVertex(vc, pose, facet.point(to, t1, raised).minus(block), u1, 0f, normal);
                emitVertex(vc, pose, facet.point(from, t1, raised).minus(block), u0, 0f, normal);
            }
        });
    }

    /**
     * @param normal {@code null} for the vertex format of {@link RenderTypes#text}
     */
    private static void emitVertex(VertexConsumer vc, PoseStack.Pose pose, Vector position, float u, float v, Vector normal) {
        vc.addVertex(pose, (float) position.x(), (float) position.y(), (float) position.z())
                .setColor(255, 255, 255, 255)
                .setUv(u, v);
        if (normal != null) {
            vc.setOverlay(OverlayTexture.NO_OVERLAY);
        }
        vc.setLight(LightCoordsUtil.FULL_BRIGHT);
        if (normal != null) {
            vc.setNormal(pose, (float) normal.x(), (float) normal.y(), (float) normal.z());
        }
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

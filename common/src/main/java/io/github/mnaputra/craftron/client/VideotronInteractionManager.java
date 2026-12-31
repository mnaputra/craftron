package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.AbstractLedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import io.github.mnaputra.craftron.videotron.VideotronRaycast.HitUV;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Handles live crosshair hover tracking, direct mouse clicks, and scroll-wheel forwarding
 * onto any Craftron Videotron surface (Milestone 2).
 */
public final class VideotronInteractionManager {
    private static final VideotronInteractionManager INSTANCE = new VideotronInteractionManager();

    private volatile HoverTarget currentHover;
    private int lastSentHoverX = -1;
    private int lastSentHoverY = -1;

    private VideotronInteractionManager() {}

    public static VideotronInteractionManager getInstance() {
        return INSTANCE;
    }

    public record HoverTarget(BlockPos controllerPos, double u, double v, int pixelX, int pixelY) {}

    public HoverTarget currentHover() {
        return currentHover;
    }

    /**
     * Called each client tick to project the player's crosshair onto any targeted LED Videotron
     * and forward pointer hover coordinates to Chromium.
     */
    public void tickHover() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.gui == null || mc.gui.screen() != null) {
            currentHover = null;
            return;
        }
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            currentHover = null;
            return;
        }

        BlockPos hitPos = blockHit.getBlockPos();
        BlockState state = mc.level.getBlockState(hitPos);
        if (!(state.getBlock() instanceof AbstractLedPanelBlock block)) {
            currentHover = null;
            return;
        }

        BlockEntity be = mc.level.getBlockEntity(hitPos);
        if (!(be instanceof LedPanelBlockEntity panel)) {
            currentHover = null;
            return;
        }
        LedPanelBlockEntity controller = panel.resolveController();
        if (!controller.isPowered() || !block.isFrontHit(state, controller, mc.player, blockHit)) {
            currentHover = null;
            return;
        }

        HitUV uv = controller.lookedAt(mc.player.getEyePosition(), blockHit.getLocation());
        if (uv == null) {
            currentHover = null;
            return;
        }
        int[] px = projectToActiveViewport(controller, uv);
        currentHover = new HoverTarget(controller.getBlockPos().immutable(), uv.u(), uv.v(), px[0], px[1]);

        if (px[0] != lastSentHoverX || px[1] != lastSentHoverY) {
            BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controller.getBlockPos());
            if (surface != null) {
                surface.sendMouseMove(px[0], px[1]);
                lastSentHoverX = px[0];
                lastSentHoverY = px[1];
            }
        }
    }

    /**
     * Dispatches a left mouse click (press + release) at the projected hit location on the Videotron.
     */
    public void handleDirectClick(BlockPos controllerPos, Vec3 hitLocation) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        BlockEntity be = mc.level.getBlockEntity(controllerPos);
        if (!(be instanceof LedPanelBlockEntity panel)) {
            return;
        }
        LedPanelBlockEntity controller = panel.resolveController();
        if (!controller.isPowered()) {
            return;
        }
        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(controller.getBlockPos());
        if (surface == null) {
            // Engine still downloading or initializing — open control screen instead so player sees status
            CraftronClientHooks.openVideotronScreen(controller.getBlockPos());
            return;
        }

        HitUV uv = controller.lookedAt(mc.player.getEyePosition(), hitLocation);
        if (uv == null) {
            return;
        }
        int[] px = projectToActiveViewport(controller, uv);
        VideotronClientManager.getInstance().notePlayerAction(controller.getBlockPos());
        surface.sendMouseMove(px[0], px[1]);
        surface.sendMouseButton(px[0], px[1], 0, true, 1);
        surface.sendMouseButton(px[0], px[1], 0, false, 1);
    }

    private static int[] projectToActiveViewport(LedPanelBlockEntity controller, HitUV uv) {
        int[] vp = VideotronClientManager.getInstance().activeViewportSize(controller);
        int maxW = Math.max(1, vp[0]);
        int maxH = Math.max(1, vp[1]);
        int px = Math.clamp((int) Math.floor(uv.u() * maxW), 0, maxW - 1);
        int py = Math.clamp((int) Math.floor(uv.v() * maxH), 0, maxH - 1);
        return new int[]{px, py};
    }

    /**
     * Intercepts mouse wheel scrolling when aiming at a Videotron while holding the Videotron Remote
     * or sneaking, forwarding smooth scrolling directly to Chromium instead of switching hotbar slots.
     *
     * @return {@code true} if the scroll event was consumed by a Videotron
     */
    public boolean handleMouseScroll(double verticalDelta) {
        if (verticalDelta == 0.0) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return false;
        }
        HoverTarget hover = this.currentHover;
        if (hover == null) {
            return false;
        }

        boolean holdingRemote = mc.player.getMainHandItem().getItem() instanceof VideotronRemoteItem
                || mc.player.getOffhandItem().getItem() instanceof VideotronRemoteItem;
        if (!holdingRemote && !mc.player.isShiftKeyDown()) {
            return false;
        }

        BrowserSurface surface = VideotronClientManager.getInstance().getSurface(hover.controllerPos());
        if (surface == null) {
            return false;
        }
        VideotronClientManager.getInstance().notePlayerWheel(hover.controllerPos());
        surface.sendMouseWheel(hover.pixelX(), hover.pixelY(), verticalDelta);
        return true;
    }
}

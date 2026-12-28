package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.BrowserConfig;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserStatus;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.TestPatternRenderer;
import io.github.mnaputra.craftron.browser.jcef.JcefBrowserEngine;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side coordinator bridging the pure-Java {@link BrowserEngine} with Minecraft 26.4.1's
 * RenderPearl GPU texture pipeline.
 * <p>
 * Key v0.2.0 optimizations &amp; fixes:
 * <ul>
 *     <li>Uploads direct RGBA {@link ByteBuffer}s straight via {@code CommandEncoder.writeToTexture}
 *     with dirty-rect partial updates — zero per-pixel loops on the render thread even at 1080p.</li>
 *     <li>Keeps Chromium tabs alive while their chunk &amp; controller remain loaded in the world,
 *     gently throttling FPS when looking away instead of closing &amp; reloading them.</li>
 * </ul>
 */
public final class VideotronClientManager {
    private static final VideotronClientManager INSTANCE = new VideotronClientManager();
    private static final long OFF_SCREEN_PAUSE_DELAY_MS = 3_000L;
    private static final long MIN_UPLOAD_INTERVAL_MS = 28L; // ~35 Hz upload cap for smooth 1080p

    private final BrowserEngine engine = new JcefBrowserEngine();
    private final Map<BlockPos, DisplaySession> sessions = new ConcurrentHashMap<>();
    private volatile boolean engineStarted = false;

    private VideotronClientManager() {}

    public static VideotronClientManager getInstance() {
        return INSTANCE;
    }

    public BrowserEngine engine() {
        return engine;
    }

    public void ensureEngineStarted() {
        if (engineStarted) {
            return;
        }
        synchronized (this) {
            if (engineStarted) {
                return;
            }
            engineStarted = true;
            Path baseDir = CraftronServices.PLATFORM.getGameDirectory().resolve(CraftronConstants.MOD_ID);
            BrowserConfig config = BrowserConfig.defaults(baseDir);
            engine.startAsync(config, (status, progress, msg) -> {
                if (status == BrowserStatus.READY || status == BrowserStatus.FAILED) {
                    CraftronConstants.LOGGER.info("[Chromium] {} — {}", status, msg);
                }
            });
        }
    }

    public BrowserSurface getSurface(BlockPos controllerPos) {
        if (controllerPos == null) {
            return null;
        }
        DisplaySession session = sessions.get(controllerPos);
        if (session == null || session.surface == null || session.surface.isClosed()) {
            return null;
        }
        return session.surface;
    }

    public Identifier prepareDisplayTexture(LedPanelBlockEntity controller) {
        ensureEngineStarted();
        BlockPos pos = controller.getBlockPos();
        DisplaySession session = sessions.computeIfAbsent(pos.immutable(), DisplaySession::new);
        session.syncAndUpload(
                engine,
                controller.getUrl(),
                controller.getResolution(),
                controller.getBrightness(),
                controller.isPowered(),
                controller.getReloadNonce()
        );
        return session.textureId;
    }

    /**
     * Checks loaded world state every 2 seconds:
     * - Removes sessions ONLY when the controller block was broken or its chunk unloaded.
     * - Gently pauses rendering when off-screen without destroying the Chromium session.
     */
    public void tickCleanup() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        long now = System.currentTimeMillis();

        Iterator<Map.Entry<BlockPos, DisplaySession>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, DisplaySession> entry = it.next();
            BlockPos pos = entry.getKey();
            DisplaySession session = entry.getValue();

            boolean stillValid = false;
            if (level != null && level.isLoaded(pos)) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof LedPanelBlockEntity panel && panel.isController()) {
                    stillValid = true;
                }
            }

            if (!stillValid) {
                session.close();
                it.remove();
            } else if (now - session.lastRenderedMs > OFF_SCREEN_PAUSE_DELAY_MS) {
                session.pauseIfRunning();
            }
        }
    }

    public void clearAllDisplays() {
        for (DisplaySession session : sessions.values()) {
            session.close();
        }
        sessions.clear();
    }

    public void shutdown() {
        clearAllDisplays();
        engine.shutdown();
    }

    private static final class DisplaySession implements AutoCloseable {
        private final BlockPos pos;
        private final Identifier textureId;
        private final BrowserFrameBuffer fallbackBuffer = new BrowserFrameBuffer(256, 144);

        private BrowserSurface surface;
        private TextureResources textureResources;
        private int texWidth = 0;
        private int texHeight = 0;

        private String appliedUrl = "";
        private VideotronResolution appliedRes = VideotronResolution.HD_1280x720;
        private VideotronBrightness appliedBrightness = VideotronBrightness.VIVID;
        private boolean appliedPowered = true;
        private int appliedReloadNonce = -1;
        private long lastUploadedGen = -1L;
        private long lastUploadTimeMs = 0L;
        private long lastFallbackRedrawMs = 0L;
        private volatile long lastRenderedMs = System.currentTimeMillis();

        private DisplaySession(BlockPos pos) {
            this.pos = pos;
            this.textureId = CraftronConstants.id(
                    "videotron/" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ()
            );
        }

        void pauseIfRunning() {
            if (surface != null && !surface.isClosed() && appliedPowered) {
                surface.setPaused(true);
                appliedPowered = false;
            }
        }

        void syncAndUpload(
                BrowserEngine engine,
                String targetUrl,
                VideotronResolution resolution,
                VideotronBrightness brightness,
                boolean powered,
                int reloadNonce
        ) {
            long now = System.currentTimeMillis();
            this.lastRenderedMs = now;
            BrowserStatus status = engine.status();

            if (powered && status == BrowserStatus.READY) {
                if (surface == null || surface.isClosed()) {
                    try {
                        surface = engine.createSurface(targetUrl, resolution.width(), resolution.height());
                        surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                        appliedUrl = targetUrl;
                        appliedRes = resolution;
                        appliedBrightness = brightness;
                        appliedReloadNonce = reloadNonce;
                        appliedPowered = true;
                        lastUploadedGen = -1L;
                    } catch (Throwable t) {
                        CraftronConstants.LOGGER.error("Failed to create browser surface at {}", pos, t);
                    }
                } else {
                    if (!appliedPowered) {
                        surface.setPaused(false);
                        appliedPowered = true;
                    }
                    if (!targetUrl.equals(appliedUrl)) {
                        surface.loadUrl(targetUrl);
                        appliedUrl = targetUrl;
                    }
                    if (resolution != appliedRes) {
                        surface.resize(resolution.width(), resolution.height());
                        appliedRes = resolution;
                    }
                    if (brightness != appliedBrightness) {
                        surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                        appliedBrightness = brightness;
                    }
                    if (reloadNonce != appliedReloadNonce) {
                        surface.reload();
                        appliedReloadNonce = reloadNonce;
                    }
                }
            } else if (surface != null && !surface.isClosed() && appliedPowered) {
                surface.setPaused(true);
                appliedPowered = false;
            }

            BrowserFrameBuffer sourceBuffer;
            if (powered && surface != null && !surface.isClosed() && surface.frameBuffer().generation() > 0L) {
                sourceBuffer = surface.frameBuffer();
            } else {
                if (now - lastFallbackRedrawMs > 200L || fallbackBuffer.generation() == 0L) {
                    TestPatternRenderer.renderStatusFrame(
                            fallbackBuffer, 256, 144, status, engine.downloadProgress(), powered
                    );
                    lastFallbackRedrawMs = now;
                }
                sourceBuffer = fallbackBuffer;
            }

            long gen = sourceBuffer.generation();
            boolean needsTexture = (textureResources == null);
            boolean throttleOk = (now - lastUploadTimeMs >= MIN_UPLOAD_INTERVAL_MS);
            if (needsTexture || (gen != lastUploadedGen && throttleOk)) {
                boolean forceFull = needsTexture || (sourceBuffer.width() != texWidth) || (sourceBuffer.height() != texHeight);
                long uploadedGen = sourceBuffer.uploadRgba(forceFull, this::uploadDirectToGpu);
                lastUploadedGen = uploadedGen;
                lastUploadTimeMs = now;
            }
        }

        private void uploadDirectToGpu(
                int width,
                int height,
                int destX,
                int destY,
                int rectW,
                int rectH,
                ByteBuffer rgbaBytes
        ) {
            if (width <= 0 || height <= 0 || rectW <= 0 || rectH <= 0) {
                return;
            }
            boolean reallocated = ensureGpuTexture(width, height);
            if (reallocated && (destX != 0 || destY != 0 || rectW != width || rectH != height)) {
                // Newly allocated texture will receive a full upload on the next call
                return;
            }
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    textureResources.texture(),
                    rgbaBytes,
                    0,
                    0,
                    destX,
                    destY,
                    rectW,
                    rectH
            );
        }

        private boolean ensureGpuTexture(int width, int height) {
            if (textureResources != null && texWidth == width && texHeight == height) {
                return false;
            }
            releaseGpuResources();

            GpuDevice device = RenderSystem.getDevice();
            GpuTexture gpuTex = device.createTexture(
                    () -> "Craftron Videotron " + pos.toShortString(),
                    5,
                    GpuFormat.RGBA8_UNORM,
                    width,
                    height,
                    1,
                    1
            );
            GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            GpuTextureView texView = device.createTextureView(gpuTex);
            this.textureResources = new TextureResources(gpuTex, texView, sampler);
            this.texWidth = width;
            this.texHeight = height;

            TextureManager tm = Minecraft.getInstance().getTextureManager();
            tm.registerProvider(textureId, new ExternalTextureProvider(textureResources));
            return true;
        }

        private void releaseGpuResources() {
            if (textureResources != null) {
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    mc.getTextureManager().release(textureId);
                }
                textureResources.close();
                textureResources = null;
            }
            texWidth = 0;
            texHeight = 0;
        }

        @Override
        public void close() {
            if (surface != null) {
                surface.close();
                surface = null;
            }
            releaseGpuResources();
        }
    }
}

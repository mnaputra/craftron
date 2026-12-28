package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.platform.NativeImage;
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
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side coordinator bridging the pure-Java {@link BrowserEngine} with Minecraft 26.4.1's
 * GPU texture pipeline ({@link TextureResources} + {@link ExternalTextureProvider}).
 */
public final class VideotronClientManager {
    private static final VideotronClientManager INSTANCE = new VideotronClientManager();
    private static final long STALE_DISPLAY_TIMEOUT_MS = 10_000L;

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

    /**
     * Prepares and returns the registered Minecraft texture {@link Identifier} for the given
     * Videotron controller, uploading any fresh browser frame to the GPU on the render thread.
     */
    public Identifier prepareDisplayTexture(LedPanelBlockEntity controller) {
        ensureEngineStarted();
        BlockPos pos = controller.getBlockPos();
        DisplaySession session = sessions.computeIfAbsent(pos.immutable(), DisplaySession::new);
        session.syncAndUpload(
                engine,
                controller.getUrl(),
                controller.getResolution(),
                controller.isPowered(),
                controller.getReloadNonce()
        );
        return session.textureId;
    }

    public void tickCleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<BlockPos, DisplaySession>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, DisplaySession> entry = it.next();
            if (now - entry.getValue().lastAccessMs > STALE_DISPLAY_TIMEOUT_MS) {
                entry.getValue().close();
                it.remove();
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
        private NativeImage stagingImage;
        private int texWidth = 0;
        private int texHeight = 0;

        private String appliedUrl = "";
        private VideotronResolution appliedRes = VideotronResolution.HD_1280x720;
        private boolean appliedPowered = true;
        private int appliedReloadNonce = -1;
        private long lastUploadedGen = -1L;
        private long lastFallbackRedrawMs = 0L;
        private long lastAccessMs = System.currentTimeMillis();

        private DisplaySession(BlockPos pos) {
            this.pos = pos;
            this.textureId = CraftronConstants.id(
                    "videotron/" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ()
            );
        }

        void syncAndUpload(
                BrowserEngine engine,
                String targetUrl,
                VideotronResolution resolution,
                boolean powered,
                int reloadNonce
        ) {
            this.lastAccessMs = System.currentTimeMillis();
            BrowserStatus status = engine.status();

            if (powered && status == BrowserStatus.READY) {
                if (surface == null || surface.isClosed()) {
                    try {
                        surface = engine.createSurface(targetUrl, resolution.width(), resolution.height());
                        appliedUrl = targetUrl;
                        appliedRes = resolution;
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
                    if (reloadNonce != appliedReloadNonce) {
                        surface.reload();
                        appliedReloadNonce = reloadNonce;
                    }
                }
            } else if (surface != null && !surface.isClosed() && appliedPowered) {
                surface.setPaused(true);
                appliedPowered = false;
            }

            // Pick active frame source: live Chromium frame when ready & powered, else crisp status/standby pattern
            BrowserFrameBuffer sourceBuffer;
            if (powered && surface != null && !surface.isClosed() && surface.frameBuffer().generation() > 0L) {
                sourceBuffer = surface.frameBuffer();
            } else {
                long now = System.currentTimeMillis();
                if (now - lastFallbackRedrawMs > 200L || fallbackBuffer.generation() == 0L) {
                    TestPatternRenderer.renderStatusFrame(
                            fallbackBuffer, 256, 144, status, engine.downloadProgress(), powered
                    );
                    lastFallbackRedrawMs = now;
                }
                sourceBuffer = fallbackBuffer;
            }

            long gen = sourceBuffer.generation();
            if (gen != lastUploadedGen || textureResources == null) {
                long uploadedGen = sourceBuffer.readSnapshot(this::uploadToGpu);
                lastUploadedGen = uploadedGen;
            }
        }

        private void uploadToGpu(int width, int height, int[] argbPixels) {
            if (width <= 0 || height <= 0 || argbPixels.length < width * height) {
                return;
            }
            ensureGpuTexture(width, height);
            for (int y = 0; y < height; y++) {
                int row = y * width;
                for (int x = 0; x < width; x++) {
                    stagingImage.setPixel(x, y, argbPixels[row + x]);
                }
            }
            stagingImage.writeToGpuTexture(
                    RenderSystem.getDevice().createCommandEncoder(),
                    textureResources.texture()
            );
        }

        private void ensureGpuTexture(int width, int height) {
            if (textureResources != null && stagingImage != null && texWidth == width && texHeight == height) {
                return;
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
            this.stagingImage = new NativeImage(width, height, false);
            this.texWidth = width;
            this.texHeight = height;

            TextureManager tm = Minecraft.getInstance().getTextureManager();
            tm.registerProvider(textureId, new ExternalTextureProvider(textureResources));
        }

        private void releaseGpuResources() {
            if (stagingImage != null) {
                stagingImage.close();
                stagingImage = null;
            }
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

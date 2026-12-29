package io.github.mnaputra.craftron.client;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.block.LedPanelMultiblockManager;
import io.github.mnaputra.craftron.browser.BrowserConfig;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserStatus;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.PrivateNetworks;
import io.github.mnaputra.craftron.browser.TestPatternRenderer;
import io.github.mnaputra.craftron.browser.jcef.JcefBrowserEngine;
import io.github.mnaputra.craftron.config.NavigationRules;
import io.github.mnaputra.craftron.network.NavigatePayload;
import io.github.mnaputra.craftron.network.ReportPlaybackPayload;
import io.github.mnaputra.craftron.network.ReportScrollPayload;
import io.github.mnaputra.craftron.network.VideotronServer;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.sync.DisplaySync;
import io.github.mnaputra.craftron.sync.PlaybackReport;
import io.github.mnaputra.craftron.videotron.BrowserBudget;
import io.github.mnaputra.craftron.videotron.DisplayActivity;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.ScreenPlacement;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 *     <li>Limits simultaneously live tabs to the nearest screens; the others freeze on their last frame.</li>
 * </ul>
 */
public final class VideotronClientManager {
    private static final VideotronClientManager INSTANCE = new VideotronClientManager();
    private static final long OFF_SCREEN_PAUSE_DELAY_MS = 3_000L;

    private final BrowserEngine engine = new JcefBrowserEngine();
    private final Map<BlockPos, DisplaySession> sessions = new ConcurrentHashMap<>();
    private volatile boolean engineStarted = false;
    private CraftronClientConfig config;
    private final ResourceLog resourceLog = new ResourceLog();
    private boolean sessionsPaused = false;
    private volatile NavigationRules navigationRules = NavigationRules.DEFAULTS;

    private VideotronClientManager() {
        engine.setNavigationFilter(this::mayNavigate);
    }

    public static VideotronClientManager getInstance() {
        return INSTANCE;
    }

    public BrowserEngine engine() {
        return engine;
    }

    public void setNavigationRules(NavigationRules rules) {
        navigationRules = rules;
    }

    /**
     * Enforces the server's rules on what pages do by themselves, such as redirects. Called by Chromium.
     */
    private boolean mayNavigate(String url, boolean mainFrame) {
        String scheme = url.substring(0, Math.max(0, url.indexOf(':'))).toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return true;
        }
        NavigationRules rules = navigationRules;
        NavigationRules.Verdict verdict = mainFrame ? rules.check(url) : rules.checkEmbedded(url);
        if (verdict == NavigationRules.Verdict.ALLOWED) {
            return true;
        }
        String host = PrivateNetworks.hostOf(url);
        CraftronConstants.LOGGER.info("Blocked navigation to {}: {}", host, verdict);
        if (mainFrame) {
            showHint(Component.translatable(verdict.translationKey(), host == null ? "" : host));
        }
        return false;
    }

    private static void showHint(Component hint) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendOverlayMessage(hint);
            }
        });
    }

    /** The local player clicked, typed, or used a navigation button. */
    public void notePlayerAction(BlockPos controllerPos) {
        DisplaySession session = sessions.get(controllerPos);
        if (session != null && session.sync != null) {
            session.sync.onPlayerAction(VideotronServer.now());
        }
    }

    /** The local player turned the mouse wheel. */
    public void notePlayerWheel(BlockPos controllerPos) {
        DisplaySession session = sessions.get(controllerPos);
        if (session != null && session.sync != null) {
            session.sync.onPlayerWheel(VideotronServer.now());
        }
    }

    /** Address of the page the local player sees on a screen. */
    public String currentUrl(LedPanelBlockEntity controller) {
        BrowserSurface surface = getSurface(controller.getBlockPos());
        String url = surface == null ? null : surface.currentUrl();
        return url == null || url.isBlank() ? controller.getUrl() : url;
    }

    /** The server did not allow where the local player went. */
    public void returnToSharedPage(BlockPos controllerPos) {
        DisplaySession session = sessions.get(controllerPos);
        if (session != null && session.sync != null) {
            session.sync.onRejected();
        }
    }

    /**
     * Whether a pause menu is open. In multiplayer and LAN worlds the game itself keeps running then, but the
     * blurred menu needs the GPU just as much.
     */
    private static boolean isGamePaused() {
        Minecraft mc = Minecraft.getInstance();
        return mc.isPaused() || mc.gui.isPausing();
    }

    /**
     * Whether the game was paused or resumed since the last {@link #tickSessions()}.
     */
    public boolean isPauseStateOutdated() {
        return sessionsPaused != isGamePaused();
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
            resourceLog.checkMemorySettings();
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
        boolean gamePaused = isGamePaused();
        if (gamePaused && session.textureResources != null) {
            return session.textureId; // Keep the last frame; no page or GPU work behind the pause menu
        }
        session.syncAndUpload(
                engine,
                gamePaused,
                controller.getUrl(),
                controller.getResolution(),
                controller.getBrightness(),
                controller.isPowered(),
                controller.getReloadNonce()
        );
        return session.textureId;
    }

    /**
     * Re-evaluates every display a few times per second:
     * <ul>
     *     <li>Closes sessions ONLY when the controller block was broken or its chunk unloaded.</li>
     *     <li>Grants live Chromium instances to the nearest screens within the configured budget.</li>
     *     <li>Adapts frame rate and spatial audio to the camera position.</li>
     *     <li>Suspends every page while the game is paused.</li>
     *     <li>Synchronizes every page with the other players.</li>
     * </ul>
     */
    public void tickSessions() {
        boolean gamePaused = isGamePaused();
        sessionsPaused = gamePaused;
        resourceLog.tick(config().resourceLogSeconds(), this::describeScreens);
        if (sessions.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Camera camera = mc.gameRenderer.mainCamera();
        boolean cameraReady = camera.isInitialized();
        Vec3 eye = camera.position();

        List<ScreenView> views = new ArrayList<>(sessions.size());
        List<BrowserBudget.Candidate<BlockPos>> candidates = new ArrayList<>(sessions.size());
        Iterator<Map.Entry<BlockPos, DisplaySession>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, DisplaySession> entry = it.next();
            BlockPos pos = entry.getKey();
            DisplaySession session = entry.getValue();

            if (level == null || !level.isLoaded(pos)
                    || !(level.getBlockEntity(pos) instanceof LedPanelBlockEntity panel) || !panel.isController()) {
                CraftronConstants.LOGGER.info("Closing Videotron at {}: removed or unloaded", pos.toShortString());
                session.close();
                it.remove();
                continue;
            }
            if (cameraReady) {
                ScreenPlacement placement = ScreenPlacement.of(
                        new IntPos(pos.getX(), pos.getY(), pos.getZ()),
                        LedPanelMultiblockManager.toFaceBasis(panel.getFacing()),
                        panel.getScreenWidth(),
                        panel.getScreenHeight()
                );
                double distance = placement.distanceTo(eye.x, eye.y, eye.z);
                views.add(new ScreenView(session, panel, placement, distance));
                candidates.add(new BrowserBudget.Candidate<>(pos, distance, panel.isPowered(), session.surface != null));
            }
        }

        Set<BlockPos> live = BrowserBudget.selectLive(candidates, config().maxActiveBrowsers());
        // Release instances before granting new ones so the budget is never exceeded
        for (ScreenView view : views) {
            view.session.setLive(live.contains(view.session.pos));
        }
        for (ScreenView view : views) {
            view.session.updateActivity(view, camera, config(), gamePaused);
        }
    }

    private String describeScreens(long elapsedMs) {
        int live = 0;
        int uploads = 0;
        for (DisplaySession session : sessions.values()) {
            live += session.surface == null ? 0 : 1;
            uploads += session.uploads;
            session.uploads = 0;
        }
        return String.format(Locale.ROOT, "screens %d, live %d, %.1f screen frames/s | game %d FPS",
                sessions.size(), live, uploads * 1000.0 / elapsedMs, Minecraft.getInstance().getFps());
    }

    private CraftronClientConfig config() {
        if (config == null) {
            config = CraftronClientConfig.load(CraftronServices.PLATFORM.getGameDirectory()
                    .resolve("config").resolve("craftron-client.json"));
        }
        return config;
    }

    private record ScreenView(
            DisplaySession session,
            LedPanelBlockEntity panel,
            ScreenPlacement placement,
            double distance
    ) {}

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

    private record SyncedBrowser(BrowserSurface surface) implements DisplaySync.Browser {
        @Override
        public void loadUrl(String url) {
            surface.loadUrl(url);
        }

        @Override
        public void applyMedia(boolean playing, double timeSeconds, double rate) {
            surface.applyMedia(playing, timeSeconds, rate);
        }

        @Override
        public void scrollTo(int x, int y) {
            surface.scrollTo(x, y);
        }
    }

    private static final class DisplaySession implements AutoCloseable, DisplaySync.Server {
        private final BlockPos pos;
        private final Identifier textureId;
        private final BrowserFrameBuffer fallbackBuffer = new BrowserFrameBuffer(256, 144);

        private BrowserSurface surface;
        private TextureResources textureResources;
        private int texWidth = 0;
        private int texHeight = 0;

        /** Lives as long as {@link #surface}. */
        private DisplaySync sync;
        private VideotronResolution appliedRes = VideotronResolution.HD_1280x720;
        private VideotronBrightness appliedBrightness = VideotronBrightness.VIVID;
        private boolean live = false;
        private boolean showingLiveFrame = false;
        private int appliedReloadNonce = -1;
        private long lastUploadedGen = -1L;
        private long lastUploadTimeMs = 0L;
        /** Since the last line in the resource log. */
        private int uploads = 0;
        private Standby drawnStandby;
        private long lastInFrontMs = System.currentTimeMillis();
        private DisplayActivity activity = new DisplayActivity(false, false, BrowserConfig.DEFAULT_FPS);

        /** Everything the standby picture depends on. */
        private record Standby(BrowserStatus status, int progressPercent, boolean powered) {}

        private DisplaySession(BlockPos pos) {
            this.pos = pos;
            this.textureId = CraftronConstants.id(
                    "videotron/" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ()
            );
        }

        /**
         * Grants or revokes this display's Chromium instance. A revoked display keeps showing its last frame
         * and reopens the shared page once granted again.
         */
        void setLive(boolean live) {
            this.live = live;
            if (!live && surface != null) {
                CraftronConstants.LOGGER.info("Freezing Videotron at {}: nearer screens use the Chromium budget",
                        pos.toShortString());
                closeSurface();
            }
        }

        void updateActivity(ScreenView view, Camera camera, CraftronClientConfig config, boolean gamePaused) {
            long now = System.currentTimeMillis();
            Vec3 eye = camera.position();
            Vector3fc forward = camera.forwardVector();
            ScreenPlacement placement = view.placement;
            if (!placement.isEntirelyBehind(eye.x, eye.y, eye.z, forward.x(), forward.y(), forward.z())) {
                lastInFrontMs = now;
            }
            boolean powered = view.panel.isPowered();
            Window window = Minecraft.getInstance().getWindow();
            activity = DisplayActivity.evaluate(
                    gamePaused,
                    powered,
                    window.isIconified() || now - lastInFrontMs > OFF_SCREEN_PAUSE_DELAY_MS,
                    view.distance,
                    config.maxFps(view.panel.getResolution(), window.isFocused())
            );
            if (surface == null || surface.isClosed()) {
                return;
            }

            surface.observePage();
            sync.tick(surface.pageState(), view.panel.shared(), gamePaused, VideotronServer.now());

            surface.setFrameRate(activity.fps());
            surface.setPaused(activity.repaintPaused());
            surface.setMediaPaused(activity.mediaPaused());
            if (activity.mediaPaused()) {
                return;
            }

            float gain = SpatialAudioCalculator.gain(
                    view.distance, config.audioRadius(), view.panel.getVolumePercent(), view.panel.isMuted() || !powered);
            float pan = SpatialAudioCalculator.pan(
                    camera.yRot(),
                    placement.centerX() - eye.x,
                    placement.centerY() - eye.y,
                    placement.centerZ() - eye.z
            );
            surface.setAudioSpatial(gain, pan);
        }

        void syncAndUpload(
                BrowserEngine engine,
                boolean gamePaused,
                String sharedUrl,
                VideotronResolution resolution,
                VideotronBrightness brightness,
                boolean powered,
                int reloadNonce
        ) {
            long now = System.currentTimeMillis();
            BrowserStatus status = engine.status();

            if (live && powered && !gamePaused && status == BrowserStatus.READY) {
                if (surface == null || surface.isClosed()) {
                    try {
                        CraftronConstants.LOGGER.info("Opening browser for Videotron at {}", pos.toShortString());
                        surface = engine.createSurface(sharedUrl, resolution.width(), resolution.height());
                        sync = new DisplaySync(Minecraft.getInstance().player.getUUID(), new SyncedBrowser(surface), this);
                        surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                        appliedRes = resolution;
                        appliedBrightness = brightness;
                        appliedReloadNonce = reloadNonce;
                        lastUploadedGen = -1L;
                    } catch (Throwable t) {
                        CraftronConstants.LOGGER.error("Failed to create browser surface at {}", pos, t);
                    }
                } else {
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
                        sync.onReload();
                        appliedReloadNonce = reloadNonce;
                    }
                }
            }

            BrowserFrameBuffer sourceBuffer;
            boolean hasLiveFrame = powered && surface != null && !surface.isClosed()
                    && surface.frameBuffer().generation() > 0L;
            if (hasLiveFrame) {
                sourceBuffer = surface.frameBuffer();
            } else if (powered && showingLiveFrame && status == BrowserStatus.READY) {
                // Over budget or reopening: keep the last live frame as a standby thumbnail
                return;
            } else {
                Standby standby = new Standby(status, Math.round(engine.downloadProgress() * 100f), powered);
                if (!standby.equals(drawnStandby)) {
                    TestPatternRenderer.renderStatusFrame(
                            fallbackBuffer, 256, 144, status, engine.downloadProgress(), powered
                    );
                    drawnStandby = standby;
                }
                sourceBuffer = fallbackBuffer;
            }

            long gen = sourceBuffer.generation();
            boolean sourceChanged = (textureResources == null) || hasLiveFrame != showingLiveFrame;
            boolean uploadDue = now - lastUploadTimeMs >= activity.uploadIntervalMs();
            if (sourceChanged || (gen != lastUploadedGen && uploadDue)) {
                long uploadedGen = sourceBuffer.uploadRgba(sourceChanged, this::uploadDirectToGpu);
                boolean uploaded = uploadedGen != BrowserFrameBuffer.NOT_UPLOADED
                        && (sourceChanged || uploadedGen != lastUploadedGen);
                if (uploaded) {
                    lastUploadedGen = uploadedGen;
                    lastUploadTimeMs = now;
                    uploads++;
                    showingLiveFrame = hasLiveFrame;
                }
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
            ensureGpuTexture(width, height);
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

        private void ensureGpuTexture(int width, int height) {
            if (textureResources != null && texWidth == width && texHeight == height) {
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
            this.texWidth = width;
            this.texHeight = height;

            TextureManager tm = Minecraft.getInstance().getTextureManager();
            tm.registerProvider(textureId, new ExternalTextureProvider(textureResources));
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

        private void closeSurface() {
            if (surface != null) {
                surface.close();
                surface = null;
                sync = null;
            }
        }

        @Override
        public void close() {
            closeSurface();
            releaseGpuResources();
        }

        // --- DisplaySync.Server ---

        @Override
        public void navigate(int baseRevision, String url, boolean byPlayer) {
            CraftronServices.PLATFORM.sendToServer(new NavigatePayload(pos, baseRevision, url, byPlayer));
        }

        @Override
        public void reportPlayback(PlaybackReport report) {
            CraftronServices.PLATFORM.sendToServer(new ReportPlaybackPayload(pos, report));
        }

        @Override
        public void reportScroll(int revision, int x, int y) {
            CraftronServices.PLATFORM.sendToServer(new ReportScrollPayload(pos, revision, x, y));
        }

        @Override
        public void onPersonalPage() {
            showHint(Component.translatable("message.craftron.personal_page"));
        }
    }
}

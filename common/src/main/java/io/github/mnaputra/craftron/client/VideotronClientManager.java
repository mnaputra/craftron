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
import io.github.mnaputra.craftron.browser.BrowserConfig;
import io.github.mnaputra.craftron.browser.BrowserEngine;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import io.github.mnaputra.craftron.browser.BrowserStatus;
import io.github.mnaputra.craftron.browser.BrowserSurface;
import io.github.mnaputra.craftron.browser.PrivateNetworks;
import io.github.mnaputra.craftron.browser.TestPatternRenderer;
import io.github.mnaputra.craftron.browser.jcef.JcefBrowserEngine;
import io.github.mnaputra.craftron.browser.media.MediaHttpServer;
import io.github.mnaputra.craftron.browser.media.SignageUri;
import io.github.mnaputra.craftron.browser.stream.HostStreamHandle;
import io.github.mnaputra.craftron.browser.stream.RemoteInputSink;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.config.NavigationRules;
import io.github.mnaputra.craftron.network.HostRelayInputPayload;
import io.github.mnaputra.craftron.network.NavigatePayload;
import io.github.mnaputra.craftron.network.RelayInputPayload;
import io.github.mnaputra.craftron.network.ReportPlaybackPayload;
import io.github.mnaputra.craftron.network.ReportScrollPayload;
import io.github.mnaputra.craftron.network.StreamActionPayload;
import io.github.mnaputra.craftron.network.SyncStreamSessionPayload;
import io.github.mnaputra.craftron.network.VideotronServer;
import io.github.mnaputra.craftron.network.VideotronStreamServer;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.stream.StreamQuality;
import io.github.mnaputra.craftron.stream.SyncMode;
import io.github.mnaputra.craftron.sync.DisplaySync;
import io.github.mnaputra.craftron.sync.PlaybackReport;
import io.github.mnaputra.craftron.videotron.BrowserBudget;
import io.github.mnaputra.craftron.videotron.DisplayActivity;
import io.github.mnaputra.craftron.videotron.ScreenPlacement;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
    private static final long HOST_HEARTBEAT_INTERVAL_MS = 2_000L;
    private static final long ACTOR_HINT_COOLDOWN_MS = 3_000L;

    private final BrowserEngine engine = new JcefBrowserEngine();
    private final Map<BlockPos, DisplaySession> sessions = new ConcurrentHashMap<>();
    private final Map<BlockPos, SyncStreamSessionPayload> streamSessions = new ConcurrentHashMap<>();
    private volatile boolean engineStarted = false;
    private CraftronClientConfig config;
    private final ResourceLog resourceLog = new ResourceLog();
    private boolean sessionsPaused = false;
    private volatile NavigationRules navigationRules = NavigationRules.DEFAULTS;
    private volatile boolean allowModeBStreaming = false;
    private volatile boolean allowModeBRemoteInput = true;
    private volatile boolean enableMediaSignage = CraftronServerConfig.MediaConfig.DEFAULTS.enableMediaSignage();
    private volatile int mediaHttpPort = CraftronServerConfig.MediaConfig.DEFAULT_HTTP_PORT;
    private volatile String mediaPublicBaseUrl = CraftronServerConfig.MediaConfig.DEFAULTS.mediaPublicBaseUrl();
    private volatile int maxMediaFileMb = CraftronServerConfig.MediaConfig.DEFAULT_MAX_FILE_MB;
    private volatile boolean enableCinemaPlayer = CraftronServerConfig.MediaConfig.DEFAULTS.enableCinemaPlayer();
    private volatile long lastActorHintMs = 0L;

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

    public void setStreamCapabilities(boolean allowModeB, boolean allowRemoteInput) {
        this.allowModeBStreaming = allowModeB;
        this.allowModeBRemoteInput = allowRemoteInput;
    }

    public boolean allowModeBStreaming() {
        return allowModeBStreaming;
    }

    public boolean allowModeBRemoteInput() {
        return allowModeBRemoteInput;
    }

    public void setMediaCapabilities(boolean enable, int port, String publicBaseUrl, int maxFileMb) {
        setMediaCapabilities(enable, port, publicBaseUrl, maxFileMb,
                CraftronServerConfig.MediaConfig.DEFAULTS.enableCinemaPlayer());
    }

    public void setMediaCapabilities(boolean enable, int port, String publicBaseUrl, int maxFileMb, boolean enableCinema) {
        this.enableMediaSignage = enable;
        this.mediaHttpPort = Math.clamp(port, 1024, 65535);
        this.mediaPublicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        this.maxMediaFileMb = Math.clamp(maxFileMb, 1, 512);
        this.enableCinemaPlayer = enableCinema;
    }

    public void resetMediaCapabilities() {
        setMediaCapabilities(
                CraftronServerConfig.MediaConfig.DEFAULTS.enableMediaSignage(),
                CraftronServerConfig.MediaConfig.DEFAULT_HTTP_PORT,
                CraftronServerConfig.MediaConfig.DEFAULTS.mediaPublicBaseUrl(),
                CraftronServerConfig.MediaConfig.DEFAULT_MAX_FILE_MB,
                CraftronServerConfig.MediaConfig.DEFAULTS.enableCinemaPlayer()
        );
    }

    public String resolveMediaBaseUrl() {
        String host = resolveRelayHost("", false);
        return ClientMediaManager.resolveMediaBaseUrl(mediaPublicBaseUrl, host, mediaHttpPort);
    }

    public SyncStreamSessionPayload streamSession(BlockPos controllerPos) {
        return streamSessions.get(controllerPos);
    }

    /**
     * Returns the active viewport dimensions {@code [width, height]} for a Videotron controller.
     * In Mode B, this reflects the live stream quality tier (e.g. {@code 854x480} after step-down)
     * rather than the controller's Mode A resolution preset, so clicks and hover map accurately.
     */
    public int[] activeViewportSize(LedPanelBlockEntity controller) {
        SyncStreamSessionPayload stream = streamSessions.get(controller.getBlockPos());
        if (stream != null && stream.mode() == SyncMode.MODE_B_HOST_STREAM && stream.hostUuid() != null) {
            StreamQuality q = stream.quality();
            return new int[]{q.width(), q.height()};
        }
        VideotronResolution res = controller.getResolution();
        return new int[]{res.width(), res.height()};
    }

    public void onStreamSession(SyncStreamSessionPayload payload) {
        BlockPos pos = payload.controllerPos().immutable();
        if (payload.mode() == SyncMode.MODE_B_HOST_STREAM) {
            streamSessions.put(pos, payload);
        } else {
            streamSessions.remove(pos);
        }
        DisplaySession session = sessions.get(pos);
        if (session != null) {
            session.onStreamSessionChanged(payload);
        }
        if (payload.noticeKey() != null && !payload.noticeKey().isBlank()) {
            String hostName = payload.hostName() == null ? "" : payload.hostName();
            showHint(Component.translatable(payload.noticeKey(), hostName));
        }
    }

    public void applyHostRelayInput(HostRelayInputPayload payload) {
        DisplaySession session = sessions.get(payload.controllerPos());
        if (session == null || !session.isHostingEpoch(payload.hostEpoch())) {
            return;
        }
        BrowserSurface surface = session.surface;
        if (surface == null || surface.isClosed()) {
            return;
        }
        int maxW = Math.max(1, session.appliedHostQuality.width());
        int maxH = Math.max(1, session.appliedHostQuality.height());
        int clampedX = Math.clamp(payload.x(), 0, maxW - 1);
        int clampedY = Math.clamp(payload.y(), 0, maxH - 1);
        switch (payload.kind()) {
            case MOUSE_MOVE -> surface.sendMouseMove(clampedX, clampedY);
            case MOUSE_DOWN -> surface.sendMouseButton(clampedX, clampedY, payload.param1(), true, payload.param2());
            case MOUSE_UP -> surface.sendMouseButton(clampedX, clampedY, payload.param1(), false, payload.param2());
            case MOUSE_WHEEL -> surface.sendMouseWheel(clampedX, clampedY, payload.param1() / 100.0);
            case KEY_DOWN -> surface.sendKeyEvent(payload.param1(), payload.param2(), true);
            case KEY_UP -> surface.sendKeyEvent(payload.param1(), payload.param2(), false);
            case CHAR_TYPED -> surface.sendCharTyped((char) payload.param1());
            case NAV_BACK -> surface.goBack();
            case NAV_FORWARD -> surface.goForward();
        }
        if (payload.kind() != RelayInputPayload.Kind.MOUSE_MOVE
                && payload.actorName() != null && !payload.actorName().isBlank()) {
            long now = System.currentTimeMillis();
            if (now - lastActorHintMs >= ACTOR_HINT_COOLDOWN_MS) {
                lastActorHintMs = now;
                showHint(Component.translatable("message.craftron.stream.controlled_by", payload.actorName()));
            }
        }
    }

    private static String resolveRelayHost(String publicHostHint, boolean forceLoopback) {
        if (forceLoopback) {
            return "127.0.0.1";
        }
        if (publicHostHint != null && !publicHostHint.isBlank()) {
            return publicHostHint.trim();
        }
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener listener = mc.getConnection();
        if (listener != null) {
            Connection conn = listener.getConnection();
            if (conn != null) {
                if (conn.isMemoryConnection()) {
                    return "127.0.0.1";
                }
                SocketAddress remote = conn.getRemoteAddress();
                if (remote instanceof InetSocketAddress isa) {
                    InetAddress addr = isa.getAddress();
                    if (addr != null) {
                        if (addr.isLoopbackAddress() || isLocalMachineAddress(addr)) {
                            return "127.0.0.1";
                        }
                        return addr.getHostAddress();
                    }
                    String host = isa.getHostString();
                    if (host != null && !host.isBlank()) {
                        return host;
                    }
                }
            }
        }
        ServerData server = mc.getCurrentServer();
        if (server == null || server.ip == null || server.ip.isBlank()) {
            return "127.0.0.1";
        }
        String parsed = ServerAddress.parseString(server.ip.trim()).getHost();
        return parsed.isBlank() ? "127.0.0.1" : parsed;
    }

    private static boolean isLocalMachineAddress(InetAddress addr) {
        try {
            return NetworkInterface.getByInetAddress(addr) != null;
        } catch (SocketException ignored) {
            return false;
        }
    }

    /**
     * Enforces the server's rules on what pages do by themselves, such as redirects. Called by Chromium.
     */
    private boolean mayNavigate(String url, boolean mainFrame) {
        String scheme = url.substring(0, Math.max(0, url.indexOf(':'))).toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return true;
        }
        if (isOwnMediaServerUrl(url)) {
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

    private boolean isOwnMediaServerUrl(String url) {
        if ((!enableMediaSignage && !enableCinemaPlayer) || url == null || url.isBlank()) {
            return false;
        }
        String base = resolveMediaBaseUrl();
        if (base == null || base.isBlank()) {
            return false;
        }
        String prefix = base + "/";
        return url.regionMatches(true, 0, prefix, 0, prefix.length()) || url.equalsIgnoreCase(base);
    }

    private static void showHint(Component hint) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendOverlayMessage(hint);
            }
        });
    }

    private static void showChatWarning(Component message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendSystemMessage(Component.literal("[Craftron] ").append(message).withStyle(ChatFormatting.YELLOW));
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
        String url = controller.getUrl();
        BlockPos pos = controller.getBlockPos();
        DisplaySession session = sessions.computeIfAbsent(pos.immutable(), DisplaySession::new);
        if (session.needsBrowser(url)) {
            ensureEngineStarted();
        }
        boolean gamePaused = isGamePaused();
        session.syncAndUpload(
                engine,
                gamePaused,
                url,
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
                ScreenPlacement placement = panel.placement();
                double distance = placement.distanceTo(eye.x, eye.y, eye.z);
                boolean needsBrowser = session.needsBrowser(panel.getUrl());
                views.add(new ScreenView(session, panel, placement, distance, needsBrowser));
                if (needsBrowser) {
                    candidates.add(new BrowserBudget.Candidate<>(pos, distance, panel.isPowered(), session.surface != null));
                }
            }
        }

        Set<BlockPos> live = BrowserBudget.selectLive(candidates, config().maxActiveBrowsers());
        // Release instances before granting new ones so the budget is never exceeded
        for (ScreenView view : views) {
            view.session.setLive(view.needsBrowser && live.contains(view.session.pos));
        }
        for (ScreenView view : views) {
            if (view.needsBrowser) {
                view.session.updateActivity(view, camera, config(), gamePaused);
            }
        }
    }

    private String describeScreens(long elapsedMs) {
        int live = 0;
        int signage = 0;
        int uploads = 0;
        for (DisplaySession session : sessions.values()) {
            live += session.surface == null ? 0 : 1;
            signage += session.showingSignage ? 1 : 0;
            uploads += session.uploads;
            session.uploads = 0;
        }
        return String.format(Locale.ROOT, "screens %d, live %d, signage %d, %.1f screen frames/s | game %d FPS",
                sessions.size(), live, signage, uploads * 1000.0 / elapsedMs, Minecraft.getInstance().getFps());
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
            double distance,
            boolean needsBrowser
    ) {}

    public void clearAllDisplays() {
        for (DisplaySession session : sessions.values()) {
            session.close();
        }
        sessions.clear();
        streamSessions.clear();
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

    private enum SurfaceRole {
        MODE_A,
        MODE_B_HOST,
        MODE_B_VIEWER,
        SIGNAGE_VIDEO,
        CINEMA
    }

    private static final class DisplaySession implements AutoCloseable, DisplaySync.Server {
        private final BlockPos pos;
        private final Identifier textureId;
        private final BrowserFrameBuffer fallbackBuffer = new BrowserFrameBuffer(256, 144);

        private BrowserSurface surface;
        private HostStreamHandle hostStream;
        private SignagePlayback signagePlayback;
        private String activeSignageVideoUrl;
        private SurfaceRole activeRole = SurfaceRole.MODE_A;
        private int activeEpoch = -1;
        private int localFallbackEpoch = -1;
        private int loopbackRetryEpoch = -1;
        private boolean streamStateRequested = false;
        private long lastHeartbeatSentMs = 0L;
        private StreamQuality appliedHostQuality = StreamQuality.SD_480P30;

        private TextureResources textureResources;
        private int texWidth = 0;
        private int texHeight = 0;

        /** Lives as long as {@link #surface}. */
        private DisplaySync sync;
        private VideotronBrightness appliedBrightness = VideotronBrightness.VIVID;
        private boolean live = false;
        private boolean showingLiveFrame = false;
        private boolean showingSignage = false;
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

        void onStreamSessionChanged(SyncStreamSessionPayload payload) {
            if (payload.hostEpoch() != localFallbackEpoch) {
                localFallbackEpoch = -1;
            }
            if (payload.hostEpoch() != loopbackRetryEpoch) {
                loopbackRetryEpoch = -1;
            }
            if (activeRole == SurfaceRole.MODE_B_HOST && payload.hostEpoch() == activeEpoch && hostStream != null
                    && payload.quality() != appliedHostQuality) {
                appliedHostQuality = payload.quality();
                hostStream.reconfigure(
                        appliedHostQuality.width(),
                        appliedHostQuality.height(),
                        appliedHostQuality.fps(),
                        appliedHostQuality.bitrateKbps(payload.maxBitrateKbps())
                );
            }
        }

        boolean isHostingEpoch(int epoch) {
            return activeRole == SurfaceRole.MODE_B_HOST && activeEpoch == epoch && surface != null && !surface.isClosed();
        }

        private SurfaceRole desiredRole(SyncStreamSessionPayload stream) {
            if (stream == null || stream.mode() != SyncMode.MODE_B_HOST_STREAM || stream.hostUuid() == null) {
                return SurfaceRole.MODE_A;
            }
            Minecraft mc = Minecraft.getInstance();
            UUID self = mc.player != null ? mc.player.getUUID() : null;
            if (Objects.equals(self, stream.hostUuid())) {
                return SurfaceRole.MODE_B_HOST;
            }
            if (localFallbackEpoch == stream.hostEpoch()) {
                return SurfaceRole.MODE_A;
            }
            return SurfaceRole.MODE_B_VIEWER;
        }

        /**
         * Grants or revokes this display's Chromium instance. Mode B hosts are exempt from budget eviction while
         * actively streaming to viewers.
         */
        void setLive(boolean live) {
            if (activeRole == SurfaceRole.MODE_B_HOST) {
                this.live = true;
                return;
            }
            this.live = live;
            if (!live && surface != null) {
                CraftronConstants.LOGGER.info("Freezing Videotron at {}: nearer screens use the Chromium budget",
                        pos.toShortString());
                closeSurface();
            }
        }

        String activeSignageVideoUrl() {
            return signagePlayback != null ? signagePlayback.resolvedVideoUrl() : null;
        }

        boolean needsBrowser(String panelUrl) {
            Optional<SignageUri> parsed = SignageUri.parse(panelUrl);
            if (parsed.isEmpty()) {
                return true;
            }
            if (parsed.get().kind() == SignageUri.Kind.CINEMA) {
                return VideotronClientManager.getInstance().enableCinemaPlayer;
            }
            return activeSignageVideoUrl() != null;
        }

        void updateActivity(ScreenView view, Camera camera, CraftronClientConfig config, boolean gamePaused) {
            VideotronClientManager manager = VideotronClientManager.getInstance();
            boolean isEmbeddedPlayer = activeRole == SurfaceRole.SIGNAGE_VIDEO || activeRole == SurfaceRole.CINEMA;
            if (!isEmbeddedPlayer) {
                if (manager.allowModeBStreaming() && !streamStateRequested) {
                    streamStateRequested = true;
                    CraftronServices.PLATFORM.sendToServer(
                            new StreamActionPayload(pos, StreamActionPayload.Action.REQUEST_STATE, 0));
                }
            }
            SyncStreamSessionPayload stream = manager.streamSession(pos);
            if (!isEmbeddedPlayer) {
                SurfaceRole wantedRole = desiredRole(stream);
                int wantedEpoch = stream != null ? stream.hostEpoch() : -1;
                if (surface != null && (wantedRole != activeRole || (wantedRole != SurfaceRole.MODE_A && wantedEpoch != activeEpoch))) {
                    closeSurface();
                    showingLiveFrame = false;
                }
            }

            long now = System.currentTimeMillis();
            Vec3 eye = camera.position();
            Vector3fc forward = camera.forwardVector();
            ScreenPlacement placement = view.placement;
            if (!placement.isEntirelyBehind(eye.x, eye.y, eye.z, forward.x(), forward.y(), forward.z())) {
                lastInFrontMs = now;
            }
            boolean powered = view.panel.isPowered();
            Window window = Minecraft.getInstance().getWindow();
            boolean isHost = activeRole == SurfaceRole.MODE_B_HOST;
            boolean offScreen = !isHost && (window.isIconified() || now - lastInFrontMs > OFF_SCREEN_PAUSE_DELAY_MS);
            int fpsCap = isHost && stream != null
                    ? stream.quality().fps()
                    : config.maxFps(view.panel.getResolution(), window.isFocused());
            activity = DisplayActivity.evaluate(
                    !isHost && gamePaused,
                    powered,
                    offScreen,
                    isHost ? 0.0 : view.distance,
                    fpsCap
            );
            if (surface == null || surface.isClosed()) {
                return;
            }

            if (activeRole == SurfaceRole.MODE_B_HOST) {
                if (now - lastHeartbeatSentMs >= HOST_HEARTBEAT_INTERVAL_MS) {
                    lastHeartbeatSentMs = now;
                    CraftronServices.PLATFORM.sendToServer(
                            new StreamActionPayload(pos, StreamActionPayload.Action.HOST_HEARTBEAT, activeEpoch));
                }
                // Shadow-sync Mode A state so failover/handoff preserves exact URL, timestamp, and scroll
                surface.observePage();
                if (sync != null) {
                    // Media keeps playing during ESC pause; do not yield lead or seek backward on resume
                    sync.tick(surface.pageState(), view.panel.shared(), false, VideotronServer.now());
                }
                StreamQuality q = stream != null ? stream.quality() : StreamQuality.SD_480P30;
                surface.resize(q.width(), q.height());
                surface.setFrameRate(q.fps());
                surface.setPaused(false);
                surface.setMediaPaused(false);
            } else if (activeRole == SurfaceRole.MODE_A) {
                surface.observePage();
                if (sync != null) {
                    // Media keeps playing during ESC pause; do not yield lead or seek backward on resume
                    sync.tick(surface.pageState(), view.panel.shared(), false, VideotronServer.now());
                }
                VideotronResolution resolution = view.panel.getResolution();
                surface.resize(resolution.width(), resolution.height());
                surface.setFrameRate(activity.fps());
                surface.setPaused(activity.repaintPaused());
                surface.setMediaPaused(activity.mediaPaused());
                if (activity.mediaPaused()) {
                    return;
                }
            } else if (activeRole == SurfaceRole.SIGNAGE_VIDEO || activeRole == SurfaceRole.CINEMA) {
                VideotronResolution resolution = view.panel.getResolution();
                surface.resize(resolution.width(), resolution.height());
                surface.setFrameRate(activity.fps());
                surface.setPaused(activity.repaintPaused());
                surface.setMediaPaused(activity.mediaPaused());
                if (activity.mediaPaused()) {
                    return;
                }
            } else {
                // MODE_B_VIEWER
                surface.setMediaPaused(activity.mediaPaused());
                if (activity.mediaPaused()) {
                    return;
                }
            }

            float gain = SpatialAudioCalculator.gain(
                    view.distance, config.audioRadius(), view.panel.getVolumePercent(), view.panel.isMuted() || !powered);
            float pan = SpatialAudioCalculator.pan(camera.yRot(), placement, eye.x, eye.y, eye.z);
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
            VideotronClientManager manager = VideotronClientManager.getInstance();
            Optional<SignageUri> signageOpt = SignageUri.parse(sharedUrl);
            if (signageOpt.isPresent()) {
                SignageUri uri = signageOpt.get();
                if (powered && uri.kind() == SignageUri.Kind.CINEMA) {
                    if (signagePlayback == null) {
                        signagePlayback = new SignagePlayback();
                    }
                    if (!manager.enableCinemaPlayer) {
                        if (surface != null) {
                            closeSurface();
                        }
                        signagePlayback.showStatusCard(
                                brightness,
                                "CINEMA",
                                "Cinema Player Disabled",
                                "Enable enableCinemaPlayer in craftron-server.json"
                        );
                        BrowserFrameBuffer cardBuffer = signagePlayback.frameBuffer();
                        long gen = cardBuffer.generation();
                        boolean sourceChanged = (textureResources == null) || !showingSignage || showingLiveFrame;
                        if (sourceChanged || (gen != lastUploadedGen && now - lastUploadTimeMs >= 16L)) {
                            long uploadedGen = cardBuffer.uploadRgba(sourceChanged, this::uploadDirectToGpu);
                            boolean uploaded = uploadedGen != BrowserFrameBuffer.NOT_UPLOADED
                                    && (sourceChanged || uploadedGen != lastUploadedGen);
                            if (uploaded) {
                                lastUploadedGen = uploadedGen;
                                lastUploadTimeMs = now;
                                uploads++;
                                showingSignage = true;
                                showingLiveFrame = false;
                            }
                        }
                        return;
                    }
                    String cinemaUrl = MediaHttpServer.cinemaPlayerUrl(
                            manager.resolveMediaBaseUrl(),
                            uri.primaryId(),
                            uri.sourceUrl(),
                            manager.config().cinemaDriftSeekThresholdSec()
                    );
                    manager.ensureEngineStarted();
                    if (surface != null && (activeRole != SurfaceRole.CINEMA
                            || !cinemaUrl.equals(activeSignageVideoUrl))) {
                        closeSurface();
                        showingLiveFrame = false;
                    }
                    if (live && engine.status() == BrowserStatus.READY) {
                        if (surface == null || surface.isClosed()) {
                            try {
                                CraftronConstants.LOGGER.info("Opening Cinema player at {}: {}",
                                        pos.toShortString(), cinemaUrl);
                                surface = engine.createSurface(cinemaUrl, resolution.width(), resolution.height());
                                sync = null;
                                activeRole = SurfaceRole.CINEMA;
                                activeEpoch = -1;
                                activeSignageVideoUrl = cinemaUrl;
                                surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                                appliedBrightness = brightness;
                                appliedReloadNonce = reloadNonce;
                                lastUploadedGen = -1L;
                            } catch (Throwable t) {
                                CraftronConstants.LOGGER.error("Failed to open Cinema player at {}", pos, t);
                            }
                        } else {
                            if (brightness != appliedBrightness) {
                                surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                                appliedBrightness = brightness;
                            }
                            if (reloadNonce != appliedReloadNonce) {
                                surface.reload();
                                appliedReloadNonce = reloadNonce;
                            }
                        }
                    }
                    boolean hasVideoFrame = surface != null && !surface.isClosed()
                            && surface.frameBuffer().generation() > 0L;
                    if (!hasVideoFrame) {
                        signagePlayback.showStatusCard(
                                brightness,
                                "CINEMA",
                                "Starting Cinema: " + uri.primaryId(),
                                "Loading HTML5 / HLS / YouTube player..."
                        );
                    }
                    BrowserFrameBuffer sourceBuffer = hasVideoFrame
                            ? surface.frameBuffer()
                            : signagePlayback.frameBuffer();
                    long gen = sourceBuffer.generation();
                    boolean sourceChanged = (textureResources == null)
                            || !showingSignage
                            || (hasVideoFrame != showingLiveFrame);
                    long minInterval = hasVideoFrame ? activity.uploadIntervalMs() : 16L;
                    if (sourceChanged || (gen != lastUploadedGen && now - lastUploadTimeMs >= minInterval)) {
                        long uploadedGen = sourceBuffer.uploadRgba(sourceChanged, this::uploadDirectToGpu);
                        boolean uploaded = uploadedGen != BrowserFrameBuffer.NOT_UPLOADED
                                && (sourceChanged || uploadedGen != lastUploadedGen);
                        if (uploaded) {
                            lastUploadedGen = uploadedGen;
                            lastUploadTimeMs = now;
                            uploads++;
                            showingSignage = true;
                            showingLiveFrame = hasVideoFrame;
                        }
                    }
                    return;
                }
                if (powered) {
                    if (signagePlayback == null) {
                        signagePlayback = new SignagePlayback();
                    }
                    signagePlayback.update(
                            uri,
                            resolution,
                            brightness,
                            reloadNonce,
                            manager.enableMediaSignage,
                            manager.resolveMediaBaseUrl(),
                            manager.maxMediaFileMb * 1024L * 1024L
                    );
                    String videoUrl = signagePlayback.resolvedVideoUrl();
                    if (videoUrl != null) {
                        manager.ensureEngineStarted();
                        if (surface != null && (activeRole != SurfaceRole.SIGNAGE_VIDEO
                                || !videoUrl.equals(activeSignageVideoUrl))) {
                            closeSurface();
                            showingLiveFrame = false;
                        }
                        if (live && engine.status() == BrowserStatus.READY) {
                            if (surface == null || surface.isClosed()) {
                                try {
                                    CraftronConstants.LOGGER.info("Opening signage video player at {}: {}",
                                            pos.toShortString(), videoUrl);
                                    surface = engine.createSurface(videoUrl, resolution.width(), resolution.height());
                                    sync = null;
                                    activeRole = SurfaceRole.SIGNAGE_VIDEO;
                                    activeEpoch = -1;
                                    activeSignageVideoUrl = videoUrl;
                                    surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                                    appliedBrightness = brightness;
                                    appliedReloadNonce = reloadNonce;
                                    lastUploadedGen = -1L;
                                } catch (Throwable t) {
                                    CraftronConstants.LOGGER.error("Failed to open signage video at {}", pos, t);
                                }
                            } else {
                                if (brightness != appliedBrightness) {
                                    surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                                    appliedBrightness = brightness;
                                }
                                if (reloadNonce != appliedReloadNonce) {
                                    surface.reload();
                                    appliedReloadNonce = reloadNonce;
                                }
                            }
                        }
                        boolean hasVideoFrame = surface != null && !surface.isClosed()
                                && surface.frameBuffer().generation() > 0L;
                        BrowserFrameBuffer sourceBuffer = hasVideoFrame
                                ? surface.frameBuffer()
                                : signagePlayback.frameBuffer();
                        long gen = sourceBuffer.generation();
                        boolean sourceChanged = (textureResources == null)
                                || !showingSignage
                                || (hasVideoFrame != showingLiveFrame);
                        long minInterval = hasVideoFrame ? activity.uploadIntervalMs() : 16L;
                        if (sourceChanged || (gen != lastUploadedGen && now - lastUploadTimeMs >= minInterval)) {
                            long uploadedGen = sourceBuffer.uploadRgba(sourceChanged, this::uploadDirectToGpu);
                            boolean uploaded = uploadedGen != BrowserFrameBuffer.NOT_UPLOADED
                                    && (sourceChanged || uploadedGen != lastUploadedGen);
                            if (uploaded) {
                                lastUploadedGen = uploadedGen;
                                lastUploadTimeMs = now;
                                uploads++;
                                showingSignage = true;
                                showingLiveFrame = hasVideoFrame;
                            }
                        }
                        return;
                    }
                    if (surface != null) {
                        closeSurface();
                    }
                    BrowserFrameBuffer signageBuffer = signagePlayback.frameBuffer();
                    long gen = signageBuffer.generation();
                    boolean sourceChanged = (textureResources == null) || !showingSignage || showingLiveFrame;
                    if (sourceChanged || (gen != lastUploadedGen && now - lastUploadTimeMs >= 16L)) {
                        long uploadedGen = signageBuffer.uploadRgba(sourceChanged, this::uploadDirectToGpu);
                        boolean uploaded = uploadedGen != BrowserFrameBuffer.NOT_UPLOADED
                                && (sourceChanged || uploadedGen != lastUploadedGen);
                        if (uploaded) {
                            lastUploadedGen = uploadedGen;
                            lastUploadTimeMs = now;
                            uploads++;
                            showingSignage = true;
                            showingLiveFrame = false;
                        }
                    }
                    return;
                }
                if (surface != null) {
                    closeSurface();
                }
                if (signagePlayback != null) {
                    signagePlayback.reset();
                }
                showingSignage = false;
            } else if (signagePlayback != null) {
                signagePlayback.reset();
                signagePlayback = null;
                showingSignage = false;
                lastUploadedGen = -1L;
            }

            BrowserStatus status = engine.status();
            SyncStreamSessionPayload stream = manager.streamSession(pos);
            SurfaceRole wantedRole = desiredRole(stream);
            int wantedEpoch = stream != null ? stream.hostEpoch() : -1;

            if (surface != null && (wantedRole != activeRole || (wantedRole != SurfaceRole.MODE_A && wantedEpoch != activeEpoch))) {
                closeSurface();
                showingLiveFrame = false;
            }

            boolean canOpen = (live || wantedRole == SurfaceRole.MODE_B_HOST) && powered && status == BrowserStatus.READY
                    && (!gamePaused || wantedRole == SurfaceRole.MODE_B_HOST);
            if (canOpen) {
                if (surface == null || surface.isClosed()) {
                    openSurface(engine, wantedRole, stream, sharedUrl, resolution, brightness, reloadNonce);
                } else {
                    if (brightness != appliedBrightness) {
                        surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                        appliedBrightness = brightness;
                    }
                    if (reloadNonce != appliedReloadNonce) {
                        surface.reload();
                        if (sync != null) {
                            sync.onReload();
                        }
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
            boolean sourceChanged = (textureResources == null) || hasLiveFrame != showingLiveFrame || showingSignage;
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
                    showingSignage = false;
                }
            }
        }

        private void openSurface(
                BrowserEngine engine,
                SurfaceRole role,
                SyncStreamSessionPayload stream,
                String sharedUrl,
                VideotronResolution resolution,
                VideotronBrightness brightness,
                int reloadNonce
        ) {
            try {
                Minecraft mc = Minecraft.getInstance();
                String dimId = mc.level != null ? mc.level.dimension().identifier().toString() : "minecraft:overworld";
                String screenKey = VideotronStreamServer.screenWireKey(dimId, pos);
                if (role == SurfaceRole.MODE_B_HOST && stream != null) {
                    StreamQuality q = stream.quality();
                    CraftronConstants.LOGGER.info("Opening isolated Mode B host browser at {} ({}, epoch {})",
                            pos.toShortString(), q.label(), stream.hostEpoch());
                    surface = engine.createIsolatedHostSurface(sharedUrl, q.width(), q.height());
                    sync = new DisplaySync(mc.player.getUUID(), new SyncedBrowser(surface), this);
                    appliedHostQuality = q;
                    String relayHost = resolveRelayHost(stream.publicHostHint(), false);
                    hostStream = engine.startHostStream(
                            surface,
                            relayHost,
                            stream.relayPort(),
                            screenKey,
                            stream.hostEpoch(),
                            stream.sessionToken(),
                            q.width(),
                            q.height(),
                            q.fps(),
                            q.bitrateKbps(stream.maxBitrateKbps()),
                            reason -> CraftronConstants.LOGGER.warn("Mode B host relay disconnected at {}: {}",
                                    pos.toShortString(), reason)
                    );
                    int epoch = stream.hostEpoch();
                    hostStream.setPressureListener(() -> {
                        if (appliedHostQuality.stepDown() != null) {
                            mc.execute(() -> CraftronServices.PLATFORM.sendToServer(
                                    new StreamActionPayload(pos, StreamActionPayload.Action.HOST_STEP_DOWN, epoch)));
                        }
                    });
                    activeRole = SurfaceRole.MODE_B_HOST;
                    activeEpoch = epoch;
                } else if (role == SurfaceRole.MODE_B_VIEWER && stream != null) {
                    StreamQuality q = stream.quality();
                    int epoch = stream.hostEpoch();
                    boolean useLoopback = (loopbackRetryEpoch == epoch);
                    String relayHost = resolveRelayHost(stream.publicHostHint(), useLoopback);
                    CraftronConstants.LOGGER.info("Connecting Mode B viewer stream at {} -> {}:{} (epoch {}, loopbackRetry={})",
                            pos.toShortString(), relayHost, stream.relayPort(), epoch, useLoopback);
                    surface = engine.createViewerStreamSurface(
                            relayHost,
                            stream.relayPort(),
                            screenKey,
                            epoch,
                            stream.sessionToken(),
                            q.width(),
                            q.height(),
                            createRemoteInputSink(epoch),
                            (reason, connectFailed) -> {
                                if (connectFailed) {
                                    ServerData currentServer = mc.getCurrentServer();
                                    boolean canRetryLoopback = !useLoopback && !"127.0.0.1".equals(relayHost)
                                            && currentServer != null && currentServer.isLan();
                                    if (canRetryLoopback) {
                                        CraftronConstants.LOGGER.info(
                                                "Mode B LAN relay {}:{} unreachable ({}); retrying 127.0.0.1:{}",
                                                relayHost, stream.relayPort(), reason, stream.relayPort());
                                        loopbackRetryEpoch = epoch;
                                        mc.execute(() -> {
                                            closeSurface();
                                            showingLiveFrame = false;
                                        });
                                        return;
                                    }
                                    CraftronConstants.LOGGER.warn("Mode B relay unreachable at {} ({}:{} — {}); falling back to Mode A locally",
                                            pos.toShortString(), relayHost, stream.relayPort(), reason);
                                    localFallbackEpoch = epoch;
                                    showHint(Component.translatable("message.craftron.stream.local_fallback"));
                                    showChatWarning(Component.literal("Mode B relay unreachable at " + relayHost + ":"
                                            + stream.relayPort() + " (" + reason + "); using Mode A locally."));
                                    mc.execute(() -> {
                                        closeSurface();
                                        showingLiveFrame = false;
                                    });
                                } else if ("Mode A selected".equals(reason)) {
                                    VideotronClientManager.getInstance().streamSessions.remove(pos);
                                    mc.execute(() -> {
                                        closeSurface();
                                        showingLiveFrame = false;
                                    });
                                }
                            }
                    );
                    surface.loadUrl(sharedUrl);
                    sync = null;
                    activeRole = SurfaceRole.MODE_B_VIEWER;
                    activeEpoch = epoch;
                } else {
                    CraftronConstants.LOGGER.info("Opening browser for Videotron at {}", pos.toShortString());
                    surface = engine.createSurface(sharedUrl, resolution.width(), resolution.height());
                    sync = new DisplaySync(mc.player.getUUID(), new SyncedBrowser(surface), this);
                    activeRole = SurfaceRole.MODE_A;
                    activeEpoch = -1;
                }
                surface.setColorAdjust(brightness.brightness(), brightness.contrast());
                appliedBrightness = brightness;
                appliedReloadNonce = reloadNonce;
                lastUploadedGen = -1L;
            } catch (Throwable t) {
                CraftronConstants.LOGGER.error("Failed to create browser surface at {}", pos, t);
            }
        }

        private RemoteInputSink createRemoteInputSink(int epoch) {
            return new RemoteInputSink() {
                private void send(RelayInputPayload.Kind kind, int x, int y, int p1, int p2) {
                    if (!VideotronClientManager.getInstance().allowModeBRemoteInput()) {
                        return;
                    }
                    CraftronServices.PLATFORM.sendToServer(
                            new RelayInputPayload(pos, epoch, kind, x, y, p1, p2, ""));
                }

                @Override
                public void onMouseMove(int x, int y) {
                    send(RelayInputPayload.Kind.MOUSE_MOVE, x, y, 0, 0);
                }

                @Override
                public void onMouseButton(int x, int y, int button, boolean down, int clickCount) {
                    send(down ? RelayInputPayload.Kind.MOUSE_DOWN : RelayInputPayload.Kind.MOUSE_UP, x, y, button, clickCount);
                }

                @Override
                public void onMouseWheel(int x, int y, double deltaY) {
                    send(RelayInputPayload.Kind.MOUSE_WHEEL, x, y, (int) Math.round(deltaY * 100.0), 0);
                }

                @Override
                public void onCharTyped(char character) {
                    send(RelayInputPayload.Kind.CHAR_TYPED, 0, 0, character, 0);
                }

                @Override
                public void onKeyEvent(int awtKeyCode, int awtModifiers, boolean down) {
                    send(down ? RelayInputPayload.Kind.KEY_DOWN : RelayInputPayload.Kind.KEY_UP, 0, 0, awtKeyCode, awtModifiers);
                }

                @Override
                public void onNavigateHistory(boolean forward) {
                    send(forward ? RelayInputPayload.Kind.NAV_FORWARD : RelayInputPayload.Kind.NAV_BACK, 0, 0, 0, 0);
                }
            };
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
            if (hostStream != null) {
                hostStream.close();
                hostStream = null;
            }
            if (surface != null) {
                surface.close();
                surface = null;
                sync = null;
            }
            activeRole = SurfaceRole.MODE_A;
            activeEpoch = -1;
            activeSignageVideoUrl = null;
        }

        @Override
        public void close() {
            if (signagePlayback != null) {
                signagePlayback.reset();
                signagePlayback = null;
            }
            showingSignage = false;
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

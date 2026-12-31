package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.PrivateNetworks;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.config.NavigationRules.Verdict;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.sync.PageAddresses;
import io.github.mnaputra.craftron.sync.PlaybackReport;
import io.github.mnaputra.craftron.sync.SharedDisplayState;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server side of shared screens: checks what players ask for against {@link CraftronServerConfig}, updates the
 * authoritative state, and passes it on to everyone who can see the screen.
 */
public final class VideotronServer {
    /** The Videotron Remote works from up to 24 blocks away. */
    private static final double CONTROL_REACH = 32.0;
    /** Players keep watching, and may carry the playback state, from farther away. */
    private static final double WATCH_REACH = 128.0;

    private static final ActionThrottle THROTTLE = new ActionThrottle();

    private VideotronServer() {}

    /** Milliseconds on the clock used by {@link SharedDisplayState}. */
    public static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    public static void onPlayerJoin(ServerPlayer player) {
        CraftronServerConfig cfg = CraftronServerConfig.get();
        CraftronServices.PLATFORM.sendToPlayer(player, new SyncRulesPayload(
                cfg.navigation(),
                cfg.stream().allowModeBStreaming(),
                cfg.stream().allowModeBRemoteInput(),
                cfg.media().enableMediaSignage(),
                cfg.media().mediaHttpPort(),
                cfg.media().mediaPublicBaseUrl(),
                cfg.media().maxMediaFileMb(),
                cfg.media().enableCinemaPlayer()
        ));
    }

    // --- Requests ----------------------------------------------------------------------------------------------------

    static void handleUpdate(UpdateVideotronPayload payload, ServerPlayer player) {
        LedPanelBlockEntity controller = controllerInReach(player, payload.controllerPos(), CONTROL_REACH);
        if (controller == null) {
            return;
        }
        if (!CraftronServerConfig.get().mayControl(isOperator(player))) {
            deny(player, Component.translatable("message.craftron.denied.control"));
            return;
        }
        if (!payload.url().isBlank()) {
            showRequestedPage(controller, payload.url(), player);
        }
        controller.applyConfiguration(payload);
    }

    private static void showRequestedPage(LedPanelBlockEntity controller, String requested, ServerPlayer player) {
        if (!CraftronServerConfig.get().mayEditUrl(isOperator(player))) {
            deny(player, Component.translatable("message.craftron.denied.url"));
            return;
        }
        String url = checkedUrl(requested, player, null);
        if (url == null) {
            return;
        }
        if (PageAddresses.samePage(url, controller.shared().url())) {
            sendPage(controller, player, true); // Everyone is there already, except perhaps this player
        } else {
            showPage(controller, url);
        }
    }

    static void handlePreset(UpdatePresetPayload payload, ServerPlayer player) {
        LedPanelBlockEntity controller = controllerInReach(player, payload.controllerPos(), CONTROL_REACH);
        int number = payload.number();
        if (controller == null || number < 1 || number > RedstoneMode.MAX_SIGNAL) {
            return;
        }
        if (!CraftronServerConfig.get().mayEditUrl(isOperator(player))) {
            deny(player, Component.translatable("message.craftron.denied.url"));
            return;
        }
        String url = payload.url().isBlank() ? "" : checkedUrl(payload.url(), player, number);
        if (url != null) {
            controller.setPreset(number, url);
        }
    }

    static void handleNavigate(NavigatePayload payload, ServerPlayer player) {
        LedPanelBlockEntity controller = controllerInReach(
                player, payload.controllerPos(), payload.byPlayer() ? CONTROL_REACH : WATCH_REACH);
        // Clients keep login pages to themselves; never spread one if it arrives anyway
        if (controller == null || !PageAddresses.isShareable(payload.url())) {
            return;
        }
        CraftronServerConfig config = CraftronServerConfig.get();
        boolean operator = isOperator(player);
        SharedDisplayState shared = controller.shared();
        if (!config.mayEditUrl(operator)) {
            if (payload.byPlayer()) {
                deny(player, Component.translatable(
                        config.mayControl(operator) ? "message.craftron.denied.url" : "message.craftron.denied.control"));
                sendPage(controller, player, true);
            } else if (player.getUUID().equals(shared.leader())) {
                showPage(controller, shared.url()); // Autoplay may not leave a fixed page, so start it over
            }
            return;
        }
        String url = checkedUrl(payload.url(), player, null);
        if (url == null) {
            sendPage(controller, player, true);
        } else if (shared.navigate(payload.baseRevision(), url, player.getUUID())) {
            controller.setChanged();
            broadcastPage(controller);
        }
        // Otherwise another player was faster, and their page is already on its way to this one
    }

    static void handlePlayback(ReportPlaybackPayload payload, ServerPlayer player) {
        PlaybackReport report = payload.report();
        boolean claim = report.kind() == PlaybackReport.Kind.CLAIM;
        LedPanelBlockEntity controller = controllerInReach(
                player, payload.controllerPos(), claim ? CONTROL_REACH : WATCH_REACH);
        if (controller == null) {
            return;
        }
        if (!CraftronServerConfig.get().mayControl(isOperator(player))) {
            if (claim) {
                deny(player, Component.translatable("message.craftron.denied.control"));
            }
            return;
        }
        if (controller.shared().report(report, player.getUUID(), now())) {
            controller.markSharedStateChanged();
            CraftronServices.PLATFORM.sendToTracking(controller, playbackPayload(controller), null);
        }
    }

    static void handleScroll(ReportScrollPayload payload, ServerPlayer player) {
        LedPanelBlockEntity controller = controllerInReach(player, payload.controllerPos(), CONTROL_REACH);
        if (controller == null
                || payload.revision() != controller.shared().revision()
                || !CraftronServerConfig.get().mayControl(isOperator(player))) {
            return;
        }
        SharedDisplayState shared = controller.shared();
        shared.setScroll(payload.x(), payload.y());
        controller.markSharedStateChanged();
        CraftronServices.PLATFORM.sendToTracking(controller, new SyncScrollPayload(
                controller.getBlockPos(), shared.revision(), shared.scrollX(), shared.scrollY()), player);
    }

    // --- Results -----------------------------------------------------------------------------------------------------

    /**
     * Shows a page to everyone, including the player who asked for it.
     */
    public static void showPage(LedPanelBlockEntity controller, String url) {
        controller.shared().setPage(url, null);
        controller.setChanged();
        broadcastPage(controller);
    }

    private static void broadcastPage(LedPanelBlockEntity controller) {
        CraftronServices.PLATFORM.sendToTracking(controller, pagePayload(controller, false), null);
    }

    private static void sendPage(LedPanelBlockEntity controller, ServerPlayer player, boolean rejected) {
        CraftronServices.PLATFORM.sendToPlayer(player, pagePayload(controller, rejected));
    }

    private static SyncPagePayload pagePayload(LedPanelBlockEntity controller, boolean rejected) {
        SharedDisplayState shared = controller.shared();
        return new SyncPagePayload(
                controller.getBlockPos(), shared.revision(), controller.getPermittedUrl(), shared.author(), rejected);
    }

    private static SyncPlaybackPayload playbackPayload(LedPanelBlockEntity controller) {
        SharedDisplayState shared = controller.shared();
        return new SyncPlaybackPayload(
                controller.getBlockPos(),
                shared.revision(),
                shared.media().playing(),
                shared.expectedTime(now()),
                (float) shared.media().rate(),
                shared.leader()
        );
    }

    // --- Checks ------------------------------------------------------------------------------------------------------

    /**
     * @return the controller of the screen, or {@code null} if this player cannot use it from where they are
     */
    private static LedPanelBlockEntity controllerInReach(ServerPlayer player, BlockPos pos, double reach) {
        if (player.isSpectator() || !THROTTLE.allow(player.getUUID(), now()) || !player.level().isLoaded(pos)) {
            return null;
        }
        if (!(player.level().getBlockEntity(pos) instanceof LedPanelBlockEntity panel)) {
            return null;
        }
        LedPanelBlockEntity controller = panel.resolveController();
        boolean reachable = controller.isController()
                && controller.computeWorldBounds().distanceToSqr(player.getEyePosition()) <= reach * reach;
        return reachable ? controller : null;
    }

    private static boolean isOperator(ServerPlayer player) {
        var server = player.level().getServer();
        return server.isSingleplayerOwner(player.nameAndId()) || server.getPlayerList().isOp(player.nameAndId());
    }

    /**
     * @param preset preset number the URL is meant for, or {@code null}
     * @return the normalized URL, or {@code null} after telling the player why it is not allowed
     */
    private static String checkedUrl(String requested, ServerPlayer player, Integer preset) {
        String url = UrlSanitizer.sanitize(requested);
        boolean replaced = url.equals(UrlSanitizer.DEFAULT_URL) && !PageAddresses.samePage(requested.trim(), url)
                && !PageAddresses.samePage("https://" + requested.trim(), url);
        Verdict verdict = replaced ? Verdict.INVALID : CraftronServerConfig.get().navigation().check(url);
        if (verdict == Verdict.ALLOWED) {
            return url;
        }
        String host = PrivateNetworks.hostOf(url);
        MutableComponent reason = Component.translatable(verdict.translationKey(), replaced || host == null ? "" : host);
        deny(player, preset == null ? reason : Component.translatable("message.craftron.denied.preset", preset, reason));
        return null;
    }

    private static void deny(ServerPlayer player, MutableComponent reason) {
        player.sendSystemMessage(Component.literal("[Craftron] ").append(reason).withStyle(ChatFormatting.RED));
    }
}

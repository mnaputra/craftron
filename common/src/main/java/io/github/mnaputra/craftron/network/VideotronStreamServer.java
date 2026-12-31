package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.stream.HostElection;
import io.github.mnaputra.craftron.stream.HostElection.Candidate;
import io.github.mnaputra.craftron.stream.HostElection.Snapshot;
import io.github.mnaputra.craftron.stream.StreamRelayServer;
import io.github.mnaputra.craftron.stream.SyncMode;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authoritative Minecraft-server coordinator for Mode B live streaming sessions, host election, failover,
 * raw input forwarding, and the dedicated {@link StreamRelayServer}.
 */
public final class VideotronStreamServer {
    private static final double CONTROL_REACH = 32.0;
    private static final int TIMEOUT_CHECK_TICKS = 20;

    private record ScreenKey(String dimension, BlockPos pos) {
        String wireKey() {
            return dimension + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
        }
    }

    private static final class ManagedSession {
        final ScreenKey key;
        final HostElection election;
        ServerLevel level;

        ManagedSession(ScreenKey key, ServerLevel level) {
            this.key = key;
            this.level = level;
            io.github.mnaputra.craftron.stream.StreamQuality defaultQ = io.github.mnaputra.craftron.stream.StreamQuality
                    .parse(CraftronServerConfig.get().stream().defaultStreamQuality(),
                            io.github.mnaputra.craftron.stream.StreamQuality.SD_480P30);
            this.election = new HostElection(defaultQ);
        }
    }

    private static final Map<ScreenKey, ManagedSession> SESSIONS = new ConcurrentHashMap<>();
    private static final ActionThrottle INPUT_THROTTLE = new ActionThrottle();
    private static volatile StreamRelayServer relayServer;
    private static int tickCounter;

    private VideotronStreamServer() {}

    public static String screenWireKey(ServerLevel level, BlockPos pos) {
        return new ScreenKey(level.dimension().identifier().toString(), pos.immutable()).wireKey();
    }

    public static String screenWireKey(String dimensionId, BlockPos pos) {
        return new ScreenKey(dimensionId, pos.immutable()).wireKey();
    }

    public static synchronized void onServerStarted(MinecraftServer server) {
        SESSIONS.clear();
        CraftronServerConfig.StreamConfig cfg = CraftronServerConfig.reload().stream();
        if (!cfg.allowModeBStreaming()) {
            CraftronConstants.LOGGER.info("Craftron Mode B streaming is disabled in config/craftron-server.json (allowModeBStreaming=false)");
            return;
        }
        StreamRelayServer relay = new StreamRelayServer(cfg.streamRelayPort(), cfg.maxHostedScreens());
        try {
            relay.start();
            relayServer = relay;
        } catch (IOException e) {
            CraftronConstants.LOGGER.error("Failed to start Mode B StreamRelayServer on port {}; Mode B disabled",
                    cfg.streamRelayPort(), e);
            relay.close();
            relayServer = null;
        }
    }

    public static synchronized void onServerStopping() {
        SESSIONS.clear();
        StreamRelayServer relay = relayServer;
        relayServer = null;
        if (relay != null) {
            relay.close();
        }
    }

    public static void onServerTick(MinecraftServer server) {
        if (++tickCounter < TIMEOUT_CHECK_TICKS || SESSIONS.isEmpty()) {
            return;
        }
        tickCounter = 0;
        long now = VideotronServer.now();
        for (ManagedSession session : SESSIONS.values()) {
            if (session.election.mode() != SyncMode.MODE_B_HOST_STREAM) {
                continue;
            }
            LedPanelBlockEntity controller = resolveLoadedController(session.level, session.key.pos());
            if (controller == null) {
                session.election.disableModeB();
                revokeRelay(session.key, "Screen removed");
                SESSIONS.remove(session.key);
                continue;
            }
            List<Candidate> candidates = trackingCandidates(session.level, controller);
            if (session.election.checkTimeout(candidates, now)) {
                applyRelayAndBroadcast(session, controller, "message.craftron.stream.host_failover");
            }
        }
    }

    public static void onPlayerDisconnect(ServerPlayer player) {
        UUID uuid = player.getUUID();
        long now = VideotronServer.now();
        for (ManagedSession session : SESSIONS.values()) {
            if (!uuid.equals(session.election.hostUuid())) {
                continue;
            }
            LedPanelBlockEntity controller = resolveLoadedController(session.level, session.key.pos());
            List<Candidate> remaining = controller == null ? List.of() : trackingCandidates(session.level, controller);
            if (session.election.yieldOrDisconnect(uuid, remaining, now)) {
                if (controller != null) {
                    applyRelayAndBroadcast(session, controller, "message.craftron.stream.host_left");
                } else {
                    revokeRelay(session.key, "Host left");
                }
            }
        }
    }

    public static void onScreenBroken(ServerLevel level, BlockPos pos) {
        ScreenKey key = new ScreenKey(level.dimension().identifier().toString(), pos.immutable());
        ManagedSession session = SESSIONS.remove(key);
        if (session != null) {
            session.election.disableModeB();
            revokeRelay(key, "Screen broken");
        }
    }

    static void handleStreamAction(StreamActionPayload payload, ServerPlayer player) {
        ServerLevel level = player.level();
        LedPanelBlockEntity controller = resolveControllerInReach(player, payload.controllerPos(),
                payload.action() == StreamActionPayload.Action.HOST_HEARTBEAT
                        || payload.action() == StreamActionPayload.Action.REQUEST_STATE ? 128.0 : CONTROL_REACH);
        if (controller == null) {
            return;
        }
        ScreenKey key = new ScreenKey(level.dimension().identifier().toString(), controller.getBlockPos().immutable());
        ManagedSession session = SESSIONS.computeIfAbsent(key, k -> new ManagedSession(k, level));
        session.level = level;

        CraftronServerConfig config = CraftronServerConfig.get();
        boolean op = isOperator(player);
        long now = VideotronServer.now();

        switch (payload.action()) {
            case REQUEST_STATE -> CraftronServices.PLATFORM.sendToPlayer(player, buildPayload(controller, session.election.snapshot(), ""));
            case HOST_HEARTBEAT -> session.election.recordHeartbeat(player.getUUID(), payload.hostEpoch(), now);
            case HOST_STEP_DOWN -> {
                if (session.election.stepDownOrFailover(player.getUUID(), payload.hostEpoch(), trackingCandidates(level, controller), now)) {
                    applyRelayAndBroadcast(session, controller, "");
                }
            }
            case ENABLE_MODE_B -> {
                if (!config.stream().allowModeBStreaming() || relayServer == null || !relayServer.isRunning()) {
                    deny(player, Component.translatable("message.craftron.stream.disabled"));
                    return;
                }
                if (!config.mayControl(op)) {
                    deny(player, Component.translatable("message.craftron.denied.control"));
                    return;
                }
                List<Candidate> candidates = trackingCandidates(level, controller);
                if (session.election.enableModeB(candidates, player.getUUID(), now)) {
                    if (!registerRelay(session)) {
                        session.election.disableModeB();
                        deny(player, Component.translatable("message.craftron.stream.max_screens"));
                        return;
                    }
                    broadcastSession(controller, session.election.snapshot(), "message.craftron.stream.enabled");
                }
            }
            case DISABLE_MODE_B -> {
                if (!config.mayControl(op)) {
                    deny(player, Component.translatable("message.craftron.denied.control"));
                    return;
                }
                session.election.disableModeB();
                revokeRelay(key, "Mode A selected");
                broadcastSession(controller, session.election.snapshot(), "message.craftron.stream.disabled_notice");
            }
            case TAKE_HOST -> {
                if (!config.stream().allowModeBStreaming() || relayServer == null || !relayServer.isRunning()) {
                    deny(player, Component.translatable("message.craftron.stream.disabled"));
                    return;
                }
                if (!config.mayControl(op)) {
                    deny(player, Component.translatable("message.craftron.denied.control"));
                    return;
                }
                Candidate requester = new Candidate(player.getUUID(), player.getName().getString(), player.connection.latency(), false);
                if (session.election.takeHost(requester, now)) {
                    if (!registerRelay(session)) {
                        session.election.disableModeB();
                        deny(player, Component.translatable("message.craftron.stream.max_screens"));
                        return;
                    }
                    broadcastSession(controller, session.election.snapshot(), "message.craftron.stream.new_host");
                }
            }
            case YIELD_HOST -> {
                if (session.election.yieldOrDisconnect(player.getUUID(), trackingCandidates(level, controller), now)) {
                    applyRelayAndBroadcast(session, controller, "message.craftron.stream.host_left");
                }
            }
            case SET_QUALITY -> {
                if (!config.stream().allowModeBStreaming() || relayServer == null || !relayServer.isRunning()) {
                    deny(player, Component.translatable("message.craftron.stream.disabled"));
                    return;
                }
                if (!config.mayControl(op)) {
                    deny(player, Component.translatable("message.craftron.denied.control"));
                    return;
                }
                io.github.mnaputra.craftron.stream.StreamQuality target =
                        io.github.mnaputra.craftron.stream.StreamQuality.byOrdinal(payload.hostEpoch());
                if (session.election.setQuality(target, now)) {
                    applyRelayAndBroadcast(session, controller, "");
                }
            }
        }
    }

    static void handleRelayInput(RelayInputPayload payload, ServerPlayer player) {
        CraftronServerConfig config = CraftronServerConfig.get();
        if (!config.stream().allowModeBStreaming() || !config.stream().allowModeBRemoteInput()) {
            return;
        }
        if (!config.mayControl(isOperator(player))) {
            return;
        }
        // Hover moves can arrive frequently; only throttle non-move events through ActionThrottle
        if (payload.kind() != RelayInputPayload.Kind.MOUSE_MOVE
                && !INPUT_THROTTLE.allow(player.getUUID(), VideotronServer.now())) {
            return;
        }
        ServerLevel level = player.level();
        LedPanelBlockEntity controller = resolveControllerInReach(player, payload.controllerPos(), CONTROL_REACH);
        if (controller == null) {
            return;
        }
        ScreenKey key = new ScreenKey(level.dimension().identifier().toString(), controller.getBlockPos().immutable());
        ManagedSession session = SESSIONS.get(key);
        if (session == null || !session.election.isValidEpoch(payload.hostEpoch())) {
            return;
        }
        UUID hostUuid = session.election.hostUuid();
        if (hostUuid == null || hostUuid.equals(player.getUUID())) {
            return;
        }
        ServerPlayer hostPlayer = level.getServer().getPlayerList().getPlayer(hostUuid);
        if (hostPlayer == null) {
            return;
        }
        String actorName = player.getName().getString();
        session.election.noteControlActor(actorName);
        CraftronServices.PLATFORM.sendToPlayer(hostPlayer, new HostRelayInputPayload(
                controller.getBlockPos(),
                payload.hostEpoch(),
                payload.kind(),
                payload.x(),
                payload.y(),
                payload.param1(),
                payload.param2(),
                actorName
        ));
    }

    private static boolean registerRelay(ManagedSession session) {
        StreamRelayServer relay = relayServer;
        if (relay == null) {
            return false;
        }
        Snapshot snap = session.election.snapshot();
        return relay.registerSession(session.key.wireKey(), snap.hostEpoch(), snap.sessionToken());
    }

    private static void revokeRelay(ScreenKey key, String reason) {
        StreamRelayServer relay = relayServer;
        if (relay != null) {
            relay.revokeSession(key.wireKey(), reason);
        }
    }

    private static void applyRelayAndBroadcast(ManagedSession session, LedPanelBlockEntity controller, String noticeKey) {
        Snapshot snap = session.election.snapshot();
        if (snap.mode() == SyncMode.MODE_B_HOST_STREAM && snap.hostUuid() != null) {
            if (!registerRelay(session)) {
                session.election.disableModeB();
                revokeRelay(session.key, "Max screens exceeded");
                broadcastSession(controller, session.election.snapshot(), "message.craftron.stream.fallback_mode_a");
                return;
            }
            broadcastSession(controller, snap, noticeKey);
        } else {
            revokeRelay(session.key, "Fallback to Mode A");
            broadcastSession(controller, snap, "message.craftron.stream.fallback_mode_a");
        }
    }

    private static void broadcastSession(LedPanelBlockEntity controller, Snapshot snap, String noticeKey) {
        CraftronServices.PLATFORM.sendToTracking(controller, buildPayload(controller, snap, noticeKey), null);
    }

    private static SyncStreamSessionPayload buildPayload(LedPanelBlockEntity controller, Snapshot snap, String noticeKey) {
        CraftronServerConfig.StreamConfig cfg = CraftronServerConfig.get().stream();
        int port = relayServer != null ? relayServer.boundPort() : cfg.streamRelayPort();
        return new SyncStreamSessionPayload(
                controller.getBlockPos(),
                snap.mode(),
                snap.hostUuid(),
                snap.hostName(),
                snap.hostEpoch(),
                port,
                cfg.streamPublicHost(),
                snap.sessionToken(),
                snap.quality(),
                cfg.maxStreamBitrateKbps(),
                snap.controlOwnerName(),
                noticeKey
        );
    }

    private static List<Candidate> trackingCandidates(ServerLevel level, LedPanelBlockEntity controller) {
        List<Candidate> result = new ArrayList<>();
        ChunkPos chunk = ChunkPos.containing(controller.getBlockPos());
        for (ServerPlayer p : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
            if (!p.isSpectator() && p.isAlive()) {
                result.add(new Candidate(p.getUUID(), p.getName().getString(), p.connection.latency(), false));
            }
        }
        return result;
    }

    private static LedPanelBlockEntity resolveLoadedController(ServerLevel level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return null;
        }
        if (level.getBlockEntity(pos) instanceof LedPanelBlockEntity panel) {
            LedPanelBlockEntity ctrl = panel.resolveController();
            return ctrl.isController() ? ctrl : null;
        }
        return null;
    }

    private static LedPanelBlockEntity resolveControllerInReach(ServerPlayer player, BlockPos pos, double reach) {
        if (player.isSpectator() || !player.level().isLoaded(pos)) {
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
        MinecraftServer server = player.level().getServer();
        return server.isSingleplayerOwner(player.nameAndId()) || server.getPlayerList().isOp(player.nameAndId());
    }

    private static void deny(ServerPlayer player, Component reason) {
        player.sendSystemMessage(Component.literal("[Craftron] ").append(reason).withStyle(ChatFormatting.RED));
    }
}

package io.github.mnaputra.craftron.stream;

import java.security.SecureRandom;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java state machine governing Mode B host election, {@code hostEpoch} fencing, quality step-down, and
 * automatic failover back to another candidate or Mode A.
 * <p>
 * Zero Minecraft imports so every edge case is unit-tested deterministically.
 */
public final class HostElection {
    /** If a host sends no heartbeat (or stays ESC-paused) for this long, failover triggers. */
    public static final long HOST_TIMEOUT_MS = 10_000L;
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Candidate(UUID uuid, String name, int pingMs, boolean paused) {}

    public record Snapshot(
            SyncMode mode,
            UUID hostUuid,
            String hostName,
            int hostEpoch,
            String sessionToken,
            StreamQuality quality,
            String controlOwnerName
    ) {}

    private final StreamQuality defaultQuality;
    private SyncMode mode = SyncMode.MODE_A_SHARED;
    private UUID hostUuid;
    private String hostName = "";
    private int hostEpoch = 0;
    private String sessionToken = "";
    private StreamQuality quality;
    private long lastHeartbeatMs;
    private String controlOwnerName = "";

    public HostElection() {
        this(StreamQuality.SD_480P30);
    }

    public HostElection(StreamQuality defaultQuality) {
        this.defaultQuality = defaultQuality == null ? StreamQuality.SD_480P30 : defaultQuality;
        this.quality = this.defaultQuality;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(mode, hostUuid, hostName, hostEpoch, sessionToken, quality, controlOwnerName);
    }

    public synchronized SyncMode mode() {
        return mode;
    }

    public synchronized UUID hostUuid() {
        return hostUuid;
    }

    public synchronized int hostEpoch() {
        return hostEpoch;
    }

    public synchronized String sessionToken() {
        return sessionToken;
    }

    public synchronized boolean isValidEpoch(int epoch) {
        return mode == SyncMode.MODE_B_HOST_STREAM && hostUuid != null && epoch == hostEpoch;
    }

    /**
     * Enables Mode B and elects the best eligible host from {@code candidates} (lowest ping, unpaused).
     *
     * @return {@code true} if a host was elected and Mode B is active; {@code false} if no candidate was eligible
     */
    public synchronized boolean enableModeB(List<Candidate> candidates, UUID preferredHost, long nowMs) {
        Candidate chosen = pickCandidate(candidates, preferredHost, null);
        if (chosen == null) {
            return false;
        }
        assignHost(chosen, nowMs);
        return true;
    }

    /**
     * Disables Mode B and returns cleanly to Mode A, incrementing {@code hostEpoch} to fence out stale packets.
     */
    public synchronized void disableModeB() {
        if (mode == SyncMode.MODE_A_SHARED && hostUuid == null) {
            return;
        }
        mode = SyncMode.MODE_A_SHARED;
        hostUuid = null;
        hostName = "";
        hostEpoch++;
        sessionToken = "";
        quality = defaultQuality;
        controlOwnerName = "";
    }

    /**
     * Assigns a specific player as the new host (e.g. "Take Host" button).
     */
    public synchronized boolean takeHost(Candidate requester, long nowMs) {
        if (requester == null || requester.paused()) {
            return false;
        }
        assignHost(requester, nowMs);
        return true;
    }

    /**
     * Current host yields voluntarily, or disconnected; elects next eligible candidate or falls back to Mode A.
     *
     * @return {@code true} if state changed (either new host elected or fell back to Mode A)
     */
    public synchronized boolean yieldOrDisconnect(UUID leavingHost, List<Candidate> remainingCandidates, long nowMs) {
        if (mode != SyncMode.MODE_B_HOST_STREAM || !Objects.equals(hostUuid, leavingHost)) {
            return false;
        }
        return failoverToNext(remainingCandidates, leavingHost, nowMs);
    }

    /**
     * Records a host heartbeat. Rejects stale epochs or non-hosts.
     */
    public synchronized boolean recordHeartbeat(UUID sender, int epoch, long nowMs) {
        if (!isValidEpoch(epoch) || !Objects.equals(hostUuid, sender)) {
            return false;
        }
        lastHeartbeatMs = nowMs;
        return true;
    }

    /**
     * Steps down quality when the active host reports upload/CPU pressure. If already at lowest tier, triggers failover.
     *
     * @return {@code true} if state changed (quality lowered or failover occurred)
     */
    public synchronized boolean stepDownOrFailover(UUID sender, int epoch, List<Candidate> candidates, long nowMs) {
        if (!isValidEpoch(epoch) || !Objects.equals(hostUuid, sender)) {
            return false;
        }
        StreamQuality lower = quality.stepDown();
        if (lower != null) {
            quality = lower;
            lastHeartbeatMs = nowMs;
            return true;
        }
        return failoverToNext(candidates, sender, nowMs);
    }

    /**
     * Manually sets the active Mode B stream quality tier without changing {@code hostEpoch} or resetting sockets.
     *
     * @return {@code true} if quality changed
     */
    public synchronized boolean setQuality(StreamQuality target, long nowMs) {
        if (mode != SyncMode.MODE_B_HOST_STREAM || hostUuid == null || target == null || quality == target) {
            return false;
        }
        quality = target;
        lastHeartbeatMs = nowMs;
        return true;
    }

    /**
     * Checks whether the current host timed out; if so, elects the next candidate or falls back to Mode A.
     *
     * @return {@code true} if failover or fallback happened
     */
    public synchronized boolean checkTimeout(List<Candidate> candidates, long nowMs) {
        if (mode != SyncMode.MODE_B_HOST_STREAM || hostUuid == null) {
            return false;
        }
        if (nowMs - lastHeartbeatMs <= HOST_TIMEOUT_MS) {
            return false;
        }
        return failoverToNext(candidates, hostUuid, nowMs);
    }

    public synchronized void noteControlActor(String actorName) {
        this.controlOwnerName = actorName == null ? "" : actorName;
    }

    private boolean failoverToNext(List<Candidate> candidates, UUID exclude, long nowMs) {
        Candidate next = pickCandidate(candidates, null, exclude);
        if (next != null) {
            assignHost(next, nowMs);
            return true;
        }
        disableModeB();
        return true;
    }

    private void assignHost(Candidate chosen, long nowMs) {
        mode = SyncMode.MODE_B_HOST_STREAM;
        hostUuid = chosen.uuid();
        hostName = chosen.name();
        hostEpoch++;
        sessionToken = newToken();
        quality = defaultQuality;
        lastHeartbeatMs = nowMs;
        controlOwnerName = "";
    }

    private static Candidate pickCandidate(List<Candidate> candidates, UUID preferred, UUID exclude) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        if (preferred != null && !preferred.equals(exclude)) {
            for (Candidate c : candidates) {
                if (preferred.equals(c.uuid()) && !c.paused()) {
                    return c;
                }
            }
        }
        return candidates.stream()
                .filter(c -> !c.paused() && !Objects.equals(c.uuid(), exclude))
                .min(Comparator.comparingInt(Candidate::pingMs).thenComparing(c -> c.uuid().toString()))
                .orElse(null);
    }

    private static String newToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}

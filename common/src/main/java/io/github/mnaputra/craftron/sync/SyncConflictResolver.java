package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.PageState.MediaState;

import java.util.UUID;

/**
 * Rules deciding who wins when several players use one screen, and when a client has to correct its own playback.
 */
public final class SyncConflictResolver {
    /** Smaller differences between players are not noticeable, while every seek interrupts playback. */
    public static final double MAX_DRIFT_SECONDS = 1.2;
    /** Leaders report every two seconds; after this long somebody else may take over. */
    public static final long LEADER_TIMEOUT_MS = 5_000L;

    private static final double MAX_RATE_DIFFERENCE = 0.01;

    private SyncConflictResolver() {}

    /**
     * The first navigation away from a page wins. A player's own quick successive navigations never conflict, even
     * if the later one was sent before the earlier one was confirmed.
     */
    static boolean acceptsNavigation(int revision, UUID author, int authorSince, int baseRevision, UUID player) {
        return baseRevision == revision
                || player.equals(author) && baseRevision < revision && baseRevision >= authorSince - 1;
    }

    /**
     * Anyone may take over the playback state deliberately; otherwise only the leader reports it while it is alive.
     */
    static boolean acceptsPlayback(SharedDisplayState state, PlaybackReport report, UUID player, long nowMs) {
        if (report.revision() != state.revision()) {
            return false;
        }
        boolean leading = player.equals(state.leader());
        return switch (report.kind()) {
            case CLAIM -> true;
            case HEARTBEAT -> leading || !state.isLeaderAlive(nowMs);
            case YIELD -> leading;
        };
    }

    static double expectedTime(SharedDisplayState.Media media, boolean led, long nowMs) {
        if (!media.playing() || !led) {
            return media.timeSeconds();
        }
        long elapsedMs = Math.clamp(nowMs - media.atMs(), 0L, LEADER_TIMEOUT_MS);
        return media.timeSeconds() + elapsedMs / 1000.0 * media.rate();
    }

    static boolean isSameRate(double a, double b) {
        return Math.abs(a - b) <= MAX_RATE_DIFFERENCE;
    }

    /**
     * What a client must do to match the shared playback state.
     *
     * @param seekTo position to jump to, or a negative value if the difference is not worth an interruption
     */
    public record Correction(boolean playing, double seekTo, double rate) {
        static final double NO_SEEK = -1.0;

        public boolean seeks() {
            return seekTo >= 0;
        }
    }

    /**
     * @return the necessary correction, or {@code null} if local playback is close enough, or must be left alone
     * because an ad is showing or the content is still loading
     */
    static Correction correct(MediaState local, double localTime, SharedDisplayState.Media shared, double expectedTime) {
        if (local.adShowing() || !local.settled()) {
            return null;
        }
        boolean endless = Double.isInfinite(local.duration());
        double target = Math.min(expectedTime, local.duration());
        boolean seek = !endless && Math.abs(localTime - target) > MAX_DRIFT_SECONDS;
        boolean ended = !local.playing() && localTime >= local.duration() - 0.3;
        boolean toggle = local.playing() != shared.playing() && !(ended && !seek);
        if (!seek && !toggle && isSameRate(local.rate(), shared.rate())) {
            return null;
        }
        return new Correction(shared.playing(), seek ? target : Correction.NO_SEEK, shared.rate());
    }
}

package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.PageState;
import io.github.mnaputra.craftron.browser.PageState.MediaState;
import io.github.mnaputra.craftron.sync.PlaybackReport.Kind;
import io.github.mnaputra.craftron.sync.SyncConflictResolver.Correction;

import java.util.UUID;

/**
 * Keeps one client's browser and the shared state of a screen together, in both directions.
 * <p>
 * Every player has a browser of their own with different ads, recommendations and logins, so clicks and keys are
 * never relayed. Instead, the outcome of what a player does (a new address, a pause, a seek, a scroll) is
 * reported, and applied by the others. Only outcomes that follow an input of the local player are reported,
 * otherwise clients would answer each other's changes, redirects and ads forever.
 */
public final class DisplaySync {
    private static final long NAVIGATION_WINDOW_MS = 10_000L;
    private static final long CLAIM_WINDOW_MS = 3_000L;
    /** Players start and seek the content on their own right after an ad. */
    private static final long AFTER_AD_MS = 1_500L;
    private static final long SCROLL_WINDOW_MS = 1_500L;
    /** Sites often change the address several times in a row; only the last one is of interest. */
    private static final long ADDRESS_STABLE_MS = 400L;
    private static final long CONFIRMATION_TIMEOUT_MS = 5_000L;
    /** Address changes this soon after loading a shared page are its redirects. */
    private static final long REDIRECT_WINDOW_MS = 10_000L;
    private static final long STRAY_TOLERANCE_MS = 6_000L;
    private static final long HEARTBEAT_MS = 2_000L;
    private static final long STALL_TOLERANCE_MS = 1_500L;
    private static final long CORRECTION_PAUSE_MS = 1_000L;
    private static final long MIN_SEEK_INTERVAL_MS = 3_000L;
    private static final long MAX_SEEK_INTERVAL_MS = 30_000L;
    private static final long SCROLL_RETRY_MS = 400L;
    private static final long SCROLL_EFFORT_MS = 10_000L;
    private static final int SCROLL_TOLERANCE = 2;

    private static final long NEVER = Long.MIN_VALUE / 2;
    private static final int UNKNOWN = Integer.MIN_VALUE;

    /** The local browser. */
    public interface Browser {
        void loadUrl(String url);

        /** @param timeSeconds position to seek to, or a negative value to stay */
        void applyMedia(boolean playing, double timeSeconds, double rate);

        void scrollTo(int x, int y);
    }

    /** The connection to the server. */
    public interface Server {
        /** @param byPlayer whether the player caused it, rather than the page on its own (e.g. autoplay) */
        void navigate(int baseRevision, String url, boolean byPlayer);

        void reportPlayback(PlaybackReport report);

        void reportScroll(int revision, int x, int y);

        /** The player went to a page that is not shown to others, such as a login form. */
        void onPersonalPage();
    }

    private final UUID self;
    private final Browser browser;
    private final Server server;

    private int appliedRevision = UNKNOWN;
    private boolean revertRequested;
    private boolean suspended;
    private long lastActionMs = NEVER;
    private long lastWheelMs = NEVER;

    private String address;
    private long addressSinceMs = NEVER;
    private String redirectedTo;
    private long redirectsUntilMs;
    private String unreported;
    private boolean unreportedByPlayer;
    private String unconfirmed;
    private long unconfirmedSinceMs;
    private boolean onPersonalPage;

    private boolean caughtUp;
    private boolean yielded;
    private boolean wasLeading;
    private int seenChanges = UNKNOWN;
    private double contentTime;
    private long unusableSinceMs = NEVER;
    private long lastAdMs = NEVER;
    private long lastReportMs = NEVER;
    private long holdUntilMs = NEVER;
    private long lastSeekMs = NEVER;
    private long seekIntervalMs = MIN_SEEK_INTERVAL_MS;

    private int knownScrollX;
    private int knownScrollY;
    private int seenScrollX;
    private int seenScrollY;
    private long scrollEffortUntilMs = NEVER;
    private long lastScrollMs = NEVER;

    public DisplaySync(UUID self, Browser browser, Server server) {
        this.self = self;
        this.browser = browser;
        this.server = server;
    }

    /** The local player clicked, typed, or used a navigation button. */
    public void onPlayerAction(long nowMs) {
        lastActionMs = nowMs;
    }

    /** The local player turned the mouse wheel. */
    public void onPlayerWheel(long nowMs) {
        lastWheelMs = nowMs;
    }

    /** The server refused what the local player did. */
    public void onRejected() {
        revertRequested = true;
    }

    /** The page is being reloaded and has to find its position again. */
    public void onReload() {
        restartPlaybackSync();
    }

    /**
     * Call a few times per second.
     *
     * @param paused whether the local game is paused, which also pauses the page
     */
    public void tick(PageState page, SharedDisplayState shared, boolean paused, long nowMs) {
        if (paused) {
            if (!suspended && isLeading(shared)) {
                yieldLead(shared);
            }
            suspended = true;
            return;
        }
        if (suspended) {
            suspended = false;
            lastActionMs = NEVER;
            restartPlaybackSync(); // The others may have watched on
        }

        boolean moved = !page.address().equals(address);
        if (moved) {
            address = page.address();
            addressSinceMs = nowMs;
        }
        boolean loading = followPage(shared, moved, nowMs);
        if (moved && !loading) {
            classifyAddress(shared, nowMs);
        }
        if (loading || reportNavigation(nowMs)) {
            return;
        }
        if (!PageAddresses.samePage(address, shared.url()) && !address.equals(redirectedTo)) {
            returnFromStray(shared, nowMs);
            return;
        }
        syncScroll(page, shared, nowMs);
        syncMedia(page.media(), shared, nowMs);
    }

    // --- Address ---------------------------------------------------------------------------------------------------

    private boolean followPage(SharedDisplayState shared, boolean moved, long nowMs) {
        if (shared.revision() == appliedRevision && !revertRequested) {
            return false;
        }
        boolean opened = appliedRevision == UNKNOWN;
        if (opened) {
            redirectsUntilMs = nowMs + REDIRECT_WINDOW_MS;
        }
        if (unconfirmed != null && PageAddresses.samePage(unconfirmed, shared.url())) {
            unconfirmed = null;
        }
        // While the server confirmed this player's navigation, they may have gone further already
        boolean confirmed = !opened && !revertRequested && self.equals(shared.author());
        boolean movedOn = confirmed && (moved || onPersonalPage || unreported != null || unconfirmed != null);
        appliedRevision = shared.revision();
        revertRequested = false;
        restartPlaybackSync();
        knownScrollX = 0;
        knownScrollY = 0;
        if (movedOn || PageAddresses.samePage(address, shared.url())) {
            return false;
        }
        load(shared, nowMs);
        return true;
    }

    private void load(SharedDisplayState shared, long nowMs) {
        browser.loadUrl(shared.url());
        redirectsUntilMs = nowMs + REDIRECT_WINDOW_MS;
        redirectedTo = null;
        unreported = null;
        unconfirmed = null;
        onPersonalPage = false;
        // Whatever the page does next is not the player's doing
        lastActionMs = NEVER;
        restartPlaybackSync();
    }

    private void classifyAddress(SharedDisplayState shared, long nowMs) {
        onPersonalPage = false;
        unreported = null;
        seenScrollX = 0;
        seenScrollY = 0;
        if (PageAddresses.samePage(address, shared.url())) {
            return;
        }
        boolean byPlayer = nowMs - lastActionMs <= NAVIGATION_WINDOW_MS;
        if (byPlayer || wasLeading && !shared.isLeaderAlive(nowMs) || isLeading(shared)) {
            unreported = address;
            unreportedByPlayer = byPlayer;
        } else if (nowMs <= redirectsUntilMs) {
            redirectedTo = address;
        }
    }

    /**
     * @return whether the server does not know the current page yet
     */
    private boolean reportNavigation(long nowMs) {
        if (unreported != null && nowMs - addressSinceMs >= ADDRESS_STABLE_MS) {
            if (PageAddresses.isShareable(unreported)) {
                server.navigate(appliedRevision, unreported, unreportedByPlayer);
                unconfirmed = unreported;
                unconfirmedSinceMs = nowMs;
            } else {
                onPersonalPage = true;
                server.onPersonalPage();
            }
            unreported = null;
        }
        if (unconfirmed != null && nowMs - unconfirmedSinceMs > CONFIRMATION_TIMEOUT_MS) {
            unconfirmed = null;
        }
        return unreported != null || unconfirmed != null;
    }

    /**
     * Brings a page that left on its own (e.g. autoplay picking another video) back to what the others watch.
     */
    private void returnFromStray(SharedDisplayState shared, long nowMs) {
        if (!onPersonalPage
                && shared.isLeaderAlive(nowMs)
                && nowMs > redirectsUntilMs
                && nowMs - lastActionMs > NAVIGATION_WINDOW_MS
                && nowMs - addressSinceMs > STRAY_TOLERANCE_MS) {
            load(shared, nowMs);
        }
    }

    // --- Scrolling -------------------------------------------------------------------------------------------------

    private void syncScroll(PageState page, SharedDisplayState shared, long nowMs) {
        boolean scrolled = page.scrollX() != seenScrollX || page.scrollY() != seenScrollY;
        seenScrollX = page.scrollX();
        seenScrollY = page.scrollY();
        if (scrolled && nowMs - Math.max(lastWheelMs, lastActionMs) <= SCROLL_WINDOW_MS) {
            knownScrollX = seenScrollX;
            knownScrollY = seenScrollY;
            scrollEffortUntilMs = NEVER;
            shared.setScroll(knownScrollX, knownScrollY);
            server.reportScroll(appliedRevision, knownScrollX, knownScrollY);
            return;
        }
        if (shared.scrollX() != knownScrollX || shared.scrollY() != knownScrollY) {
            knownScrollX = shared.scrollX();
            knownScrollY = shared.scrollY();
            scrollEffortUntilMs = nowMs + SCROLL_EFFORT_MS;
        }
        if (nowMs > scrollEffortUntilMs) {
            return;
        }
        // A page that is still loading may not be tall enough yet, so keep trying for a while
        boolean reached = Math.abs(seenScrollX - knownScrollX) <= SCROLL_TOLERANCE
                && Math.abs(seenScrollY - knownScrollY) <= SCROLL_TOLERANCE;
        if (reached) {
            scrollEffortUntilMs = NEVER;
        } else if (nowMs - lastScrollMs >= SCROLL_RETRY_MS) {
            lastScrollMs = nowMs;
            browser.scrollTo(knownScrollX, knownScrollY);
        }
    }

    // --- Playback --------------------------------------------------------------------------------------------------

    private void syncMedia(MediaState media, SharedDisplayState shared, long nowMs) {
        boolean leading = isLeading(shared);
        if (leading) {
            wasLeading = true;
        } else if (shared.leader() != null) {
            wasLeading = self.equals(shared.leader());
            yielded &= wasLeading;
        } else {
            yielded = false;
        }

        if (media == null || media.adShowing() || !media.settled()) {
            if (unusableSinceMs == NEVER) {
                unusableSinceMs = nowMs;
            }
            boolean ad = media != null && media.adShowing();
            if (ad) {
                lastAdMs = nowMs;
                seenChanges = UNKNOWN; // The ad's own plays and pauses
            }
            if (leading && (ad || nowMs - unusableSinceMs > STALL_TOLERANCE_MS)) {
                yieldLead(shared);
            }
            return;
        }
        unusableSinceMs = NEVER;

        double time = media.timeAt(nowMs * 1_000_000L);
        boolean changed = seenChanges != UNKNOWN && media.changes() != seenChanges;
        seenChanges = media.changes();
        if (changed && nowMs - lastActionMs <= CLAIM_WINDOW_MS && nowMs - lastAdMs > AFTER_AD_MS) {
            report(Kind.CLAIM, media, time, nowMs);
            // Until it is confirmed, the shared state still says the opposite
            holdUntilMs = nowMs + CORRECTION_PAUSE_MS + 500L;
            return;
        }
        if (nowMs < holdUntilMs) {
            return;
        }
        if (leading && caughtUp) {
            contentTime = time;
            if (changed || nowMs - lastReportMs >= HEARTBEAT_MS) {
                report(Kind.HEARTBEAT, media, time, nowMs);
            }
            return;
        }
        SharedDisplayState.Media target = shared.media();
        boolean led = shared.isLeaderAlive(nowMs) && !self.equals(shared.leader());
        if (target != null && (led || !caughtUp)) {
            caughtUp = true;
            double expected = leading ? target.timeSeconds() : shared.expectedTime(nowMs);
            follow(media, SyncConflictResolver.correct(media, time, target, expected), nowMs);
            return;
        }
        // Nobody carries the playback state, so offer to
        boolean agrees = media.playing() && (target == null || target.playing());
        if (agrees && nowMs - lastReportMs >= HEARTBEAT_MS) {
            report(Kind.HEARTBEAT, media, time, nowMs);
        }
    }

    private void follow(MediaState media, Correction correction, long nowMs) {
        if (correction == null) {
            if (nowMs - lastSeekMs > MAX_SEEK_INTERVAL_MS) {
                seekIntervalMs = MIN_SEEK_INTERVAL_MS;
            }
            return;
        }
        double seekTo = correction.seekTo();
        if (correction.seeks()) {
            if (nowMs - lastSeekMs < seekIntervalMs) {
                seekTo = Correction.NO_SEEK;
            } else {
                // A connection too slow to keep up would otherwise do nothing but seek and buffer
                boolean again = nowMs - lastSeekMs < 2 * seekIntervalMs;
                seekIntervalMs = again ? Math.min(MAX_SEEK_INTERVAL_MS, 2 * seekIntervalMs) : MIN_SEEK_INTERVAL_MS;
                lastSeekMs = nowMs;
            }
        }
        if (seekTo < 0 && media.playing() == correction.playing()
                && SyncConflictResolver.isSameRate(media.rate(), correction.rate())) {
            return;
        }
        browser.applyMedia(correction.playing(), seekTo, correction.rate());
        holdUntilMs = nowMs + CORRECTION_PAUSE_MS;
    }

    private void report(Kind kind, MediaState media, double time, long nowMs) {
        caughtUp = true;
        yielded = false;
        lastReportMs = nowMs;
        contentTime = time;
        server.reportPlayback(new PlaybackReport(appliedRevision, kind, media.playing(), time, media.rate()));
    }

    private void yieldLead(SharedDisplayState shared) {
        yielded = true;
        server.reportPlayback(new PlaybackReport(
                appliedRevision, Kind.YIELD, shared.media().playing(), contentTime, shared.media().rate()));
    }

    private boolean isLeading(SharedDisplayState shared) {
        return !yielded && self.equals(shared.leader()) && shared.media() != null;
    }

    private void restartPlaybackSync() {
        caughtUp = false;
        yielded = false;
        wasLeading = false;
        seenChanges = UNKNOWN;
        unusableSinceMs = NEVER;
        lastAdMs = NEVER;
        lastReportMs = NEVER;
        holdUntilMs = NEVER;
        lastSeekMs = NEVER;
        seekIntervalMs = MIN_SEEK_INTERVAL_MS;
        scrollEffortUntilMs = NEVER;
    }
}

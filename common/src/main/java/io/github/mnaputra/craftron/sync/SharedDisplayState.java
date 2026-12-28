package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.UrlSanitizer;

import java.util.Objects;
import java.util.UUID;

/**
 * The page a Videotron shows to everyone: address, playback position, and scroll position.
 * The server's copy is authoritative; clients hold a mirror of it.
 * <p>
 * {@link #revision()} increases with every change of page. Reports about playback and scrolling name the revision
 * they belong to, so late ones about a previous page are recognized. The playback position comes from one client
 * at a time, the leader, because every player sees different ads and buffers differently.
 * <p>
 * Times in milliseconds are from {@code System.nanoTime()} and never leave this process.
 */
public final class SharedDisplayState {
    private static final int MAX_SCROLL = 10_000_000;

    private String url = UrlSanitizer.DEFAULT_URL;
    private int revision;
    private UUID author;
    private int authorSince;
    private Media media;
    private UUID leader;
    private int scrollX;
    private int scrollY;

    /**
     * @param timeSeconds position at {@code atMs}
     */
    public record Media(boolean playing, double timeSeconds, double rate, long atMs) {}

    public String url() {
        return url;
    }

    public int revision() {
        return revision;
    }

    /** Player whose own browser led everyone to this page, or {@code null} if it was set in any other way. */
    public UUID author() {
        return author;
    }

    /** Playback state, or {@code null} while nobody has reported any on this page. */
    public Media media() {
        return media;
    }

    public UUID leader() {
        return leader;
    }

    public int scrollX() {
        return scrollX;
    }

    public int scrollY() {
        return scrollY;
    }

    /**
     * Shows a page to everyone.
     *
     * @param newAuthor player who is already on that page in their own browser, or {@code null}
     */
    public void setPage(String newUrl, UUID newAuthor) {
        revision++;
        if (newAuthor == null || !newAuthor.equals(author)) {
            authorSince = revision;
        }
        url = newUrl;
        author = newAuthor;
        resetPlayback();
    }

    /**
     * @param baseRevision revision the player was looking at
     * @return whether the player's navigation counts; otherwise somebody else was faster
     */
    public boolean navigate(int baseRevision, String newUrl, UUID player) {
        if (!SyncConflictResolver.acceptsNavigation(revision, author, authorSince, baseRevision, player)) {
            return false;
        }
        setPage(newUrl, player);
        return true;
    }

    /**
     * @return whether the shared playback state changed
     */
    public boolean report(PlaybackReport report, UUID player, long nowMs) {
        if (!SyncConflictResolver.acceptsPlayback(this, report, player, nowMs)) {
            return false;
        }
        if (report.kind() == PlaybackReport.Kind.YIELD) {
            media = new Media(media.playing(), report.timeSeconds(), media.rate(), nowMs);
            leader = null;
        } else {
            media = new Media(report.playing(), report.timeSeconds(), report.rate(), nowMs);
            leader = player;
        }
        return true;
    }

    public boolean isLeaderAlive(long nowMs) {
        return leader != null && media != null && nowMs - media.atMs() <= SyncConflictResolver.LEADER_TIMEOUT_MS;
    }

    /** Playback position now. It only advances while a leader is watching. */
    public double expectedTime(long nowMs) {
        return media == null ? 0 : SyncConflictResolver.expectedTime(media, leader != null, nowMs);
    }

    public void setScroll(int x, int y) {
        scrollX = Math.clamp(x, 0, MAX_SCROLL);
        scrollY = Math.clamp(y, 0, MAX_SCROLL);
    }

    /** Overwrites a client's mirror with a page announced by the server. */
    public void mirrorPage(int newRevision, String newUrl, UUID newAuthor) {
        if (newRevision != revision || !Objects.equals(newUrl, url)) {
            resetPlayback();
        }
        revision = newRevision;
        url = newUrl;
        author = newAuthor;
        authorSince = newRevision;
    }

    /** Overwrites the playback state, with a position that is valid at {@code nowMs}. */
    public void mirrorPlayback(boolean playing, double timeSeconds, double rate, UUID newLeader, long nowMs) {
        media = new Media(playing, timeSeconds, rate, nowMs);
        leader = newLeader;
    }

    public void resetPlayback() {
        media = null;
        leader = null;
        scrollX = 0;
        scrollY = 0;
    }

    /** Takes over the page of another screen this one was merged with or split from. */
    public void copyPageFrom(SharedDisplayState other, long nowMs) {
        revision = Math.max(revision, other.revision);
        setPage(other.url, null);
        if (other.media != null) {
            mirrorPlayback(other.media.playing(), other.expectedTime(nowMs), other.media.rate(), null, nowMs);
        }
        setScroll(other.scrollX, other.scrollY);
    }
}

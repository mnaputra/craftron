package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.PageState.MediaState;
import io.github.mnaputra.craftron.sync.PlaybackReport.Kind;
import io.github.mnaputra.craftron.sync.SharedDisplayState.Media;
import io.github.mnaputra.craftron.sync.SyncConflictResolver.Correction;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncConflictResolverTest {
    private static final UUID ANA = new UUID(0, 1);
    private static final UUID BUDI = new UUID(0, 2);
    private static final Media PLAYING = new Media(true, 60, 1, 0);
    private static final Media PAUSED = new Media(false, 60, 1, 0);

    private static MediaState local(boolean playing, boolean settled, boolean ad, double duration) {
        return new MediaState(playing, settled, ad, 0, duration, 1, 0, 0);
    }

    private static Correction correct(double localTime, Media shared) {
        return SyncConflictResolver.correct(local(true, true, false, 600), localTime, shared, shared.timeSeconds());
    }

    @Test
    void driftUpToTheLimitIsLeftAlone() {
        assertNull(correct(60, PLAYING));
        assertNull(correct(58.81, PLAYING));
        assertNull(correct(61.19, PLAYING));
    }

    @Test
    void largerDriftSeeksInBothDirections() {
        assertEquals(new Correction(true, 60, 1), correct(58.7, PLAYING));
        assertEquals(new Correction(true, 60, 1), correct(61.3, PLAYING));
    }

    @Test
    void pausingDoesNotSeekWithoutNeed() {
        Correction correction = correct(60.5, PAUSED);
        assertNotNull(correction);
        assertFalse(correction.playing());
        assertFalse(correction.seeks());
    }

    @Test
    void adsAndLoadingContentAreNeverTouched() {
        assertNull(SyncConflictResolver.correct(local(true, true, true, 15), 3, PLAYING, 60));
        assertNull(SyncConflictResolver.correct(local(false, true, true, 15), 3, PLAYING, 60));
        assertNull(SyncConflictResolver.correct(local(true, false, false, 600), 3, PLAYING, 60));
    }

    @Test
    void liveStreamsAreNotSeeked() {
        MediaState live = local(true, true, false, Double.POSITIVE_INFINITY);
        assertNull(SyncConflictResolver.correct(live, 5000, PLAYING, 60));
        Correction paused = SyncConflictResolver.correct(live, 5000, PAUSED, 60);
        assertNotNull(paused);
        assertFalse(paused.seeks());
    }

    @Test
    void finishedVideoIsNotRestarted() {
        MediaState ended = local(false, true, false, 100);
        assertNull(SyncConflictResolver.correct(ended, 100, new Media(true, 130, 1, 0), 130));
        // ...unless the others are elsewhere again
        assertEquals(new Correction(true, 60, 1), SyncConflictResolver.correct(ended, 100, PLAYING, 60));
    }

    @Test
    void playbackSpeedIsAdopted() {
        assertEquals(new Correction(true, -1, 1.5), correct(60, new Media(true, 60, 1.5, 0)));
    }

    @Test
    void expectedTimeAdvancesOnlyWhilePlayingUnderALeader() {
        assertEquals(62, SyncConflictResolver.expectedTime(PLAYING, true, 2_000), 1e-9);
        assertEquals(63, SyncConflictResolver.expectedTime(new Media(true, 60, 1.5, 0), true, 2_000), 1e-9);
        assertEquals(60, SyncConflictResolver.expectedTime(PAUSED, true, 2_000), 1e-9);
        assertEquals(60, SyncConflictResolver.expectedTime(PLAYING, false, 2_000), 1e-9);
        // The leader has disappeared: nobody watches any further
        assertEquals(65, SyncConflictResolver.expectedTime(PLAYING, true, 60_000), 1e-9);
    }

    @Test
    void firstNavigationWins() {
        SharedDisplayState state = new SharedDisplayState();
        assertTrue(state.navigate(0, "https://a.test/", ANA));
        assertFalse(state.navigate(0, "https://b.test/", BUDI));
        assertEquals("https://a.test/", state.url());
        assertTrue(state.navigate(1, "https://b.test/", BUDI));
        assertEquals(2, state.revision());
    }

    @Test
    void ownQuickNavigationsDoNotConflict() {
        SharedDisplayState state = new SharedDisplayState();
        assertTrue(state.navigate(0, "https://a.test/1", ANA));
        assertTrue(state.navigate(0, "https://a.test/2", ANA));
        assertTrue(state.navigate(1, "https://a.test/3", ANA));
        // Budi took over, so what Ana did before noticing no longer counts
        assertTrue(state.navigate(3, "https://b.test/", BUDI));
        assertFalse(state.navigate(3, "https://a.test/4", ANA));
        assertTrue(state.navigate(4, "https://a.test/5", ANA));
        assertFalse(state.navigate(2, "https://a.test/6", ANA));
    }

    @Test
    void reportsAboutAnotherPageAreIgnored() {
        SharedDisplayState state = new SharedDisplayState();
        state.setPage("https://a.test/", null);
        assertFalse(state.report(new PlaybackReport(0, Kind.CLAIM, true, 10, 1), ANA, 0));
        assertFalse(state.report(new PlaybackReport(2, Kind.HEARTBEAT, true, 10, 1), ANA, 0));
        assertNull(state.media());
    }

    @Test
    void onlyOneClientLeadsUntilItYieldsOrFallsSilent() {
        SharedDisplayState state = new SharedDisplayState();
        assertTrue(state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 10, 1), ANA, 0));
        assertFalse(state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 2, 1), BUDI, 1_000));
        assertFalse(state.report(new PlaybackReport(0, Kind.YIELD, true, 2, 1), BUDI, 1_000));
        assertEquals(ANA, state.leader());

        assertTrue(state.report(new PlaybackReport(0, Kind.YIELD, true, 12, 1), ANA, 2_000));
        assertNull(state.leader());
        assertEquals(12, state.expectedTime(4_000), 1e-9);
        assertTrue(state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 14, 1), BUDI, 4_000));

        assertFalse(state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 90, 1), ANA, 8_999));
        assertTrue(state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 90, 1), ANA, 9_001));
    }

    @Test
    void deliberateActionAlwaysTakesOver() {
        SharedDisplayState state = new SharedDisplayState();
        state.report(new PlaybackReport(0, Kind.HEARTBEAT, true, 10, 1), ANA, 0);
        assertTrue(state.report(new PlaybackReport(0, Kind.CLAIM, false, 11, 1), BUDI, 1_000));
        assertEquals(BUDI, state.leader());
        assertFalse(state.media().playing());
    }

    @Test
    void reportsAreClamped() {
        PlaybackReport report = new PlaybackReport(0, Kind.byOrdinal(99), true, Double.NaN, 100);
        assertEquals(Kind.HEARTBEAT, report.kind());
        assertEquals(0, report.timeSeconds());
        assertEquals(PlaybackReport.MAX_RATE, report.rate());
    }
}

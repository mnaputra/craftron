package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.sync.SharedScreenSimulation.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisplaySyncTest {
    private static final String START = "https://www.youtube.com/watch?v=start";
    private static final String NEXT = "https://www.youtube.com/watch?v=next";
    private static final String OTHER = "https://www.youtube.com/watch?v=other";
    /** Drift tolerated by the mod, plus what accumulates until it is noticed and corrected. */
    private static final double MAX_DIFFERENCE = SyncConflictResolver.MAX_DRIFT_SECONDS + 0.5;

    private SharedScreenSimulation screen;
    private Player ana;
    private Player budi;
    private Player citra;

    @BeforeEach
    void threePlayersWatch() {
        screen = new SharedScreenSimulation(START);
        ana = screen.join("Ana", 20);
        budi = screen.join("Budi", 60);
        citra = screen.join("Citra", 150);
    }

    private void assertTogether(String url, boolean playing) {
        for (Player player : screen.players) {
            assertTrue(PageAddresses.samePage(url, player.address), player.name + " is at " + player.address);
            assertEquals(playing, player.isPlaying(), player.name + " playing");
            assertEquals(ana.time(), player.time(), MAX_DIFFERENCE, player.name + " position");
            assertEquals(ana.rate(), player.rate(), player.name + " speed");
        }
    }

    @Test
    void watchingTogetherCausesNoCorrections() {
        screen.run(60);
        assertTogether(START, true);
        assertEquals(0, screen.navigations);
        assertEquals(0, screen.claims);
        assertEquals(0, ana.seeks + budi.seeks + citra.seeks);
        assertEquals(3, ana.loads + budi.loads + citra.loads);
    }

    @Test
    void everyoneFollowsANavigationExactlyOnce() {
        screen.run(10);
        budi.click(NEXT);
        screen.run(40);
        assertTogether(NEXT, true);
        assertEquals(1, screen.navigations);
        assertEquals(2, budi.loads);
        assertEquals(2, ana.loads);
        assertEquals(2, citra.loads);
    }

    @Test
    void pauseSeekAndSpeedApplyToEveryone() {
        screen.run(10);
        citra.togglePlayback();
        screen.run(3);
        assertTogether(START, false);
        screen.run(30);
        assertTogether(START, false);

        ana.togglePlayback();
        screen.run(4);
        assertTogether(START, true);

        budi.seek(200);
        screen.run(5);
        assertTogether(START, true);
        assertTrue(ana.time() > 200);

        citra.setRate(1.5);
        screen.run(5);
        assertTogether(START, true);
        assertEquals(1.5, ana.rate());
        assertEquals(4, screen.claims);
        assertEquals(0, screen.navigations);
    }

    @Test
    void lateJoinerCatchesUp() {
        screen.run(100);
        Player dewi = screen.join("Dewi", 80);
        screen.run(6);
        assertTogether(START, true);
        assertEquals(1, dewi.seeks);
        assertTrue(dewi.time() > 100);
        assertEquals(0, ana.seeks);
    }

    @Test
    void lateJoinerSeesAPausedVideo() {
        screen.run(50);
        ana.togglePlayback();
        screen.run(20);
        screen.join("Dewi", 80);
        screen.run(6);
        assertTogether(START, false);
    }

    @Test
    void lateJoinerWithAnAdDoesNotDisturbAnyone() {
        screen.run(100);
        Player dewi = screen.join("Dewi", 80);
        dewi.showAd(20);
        double before = ana.time();
        screen.run(15);
        assertTrue(dewi.inAd());
        assertEquals(before + 15, ana.time(), 0.2);
        assertEquals(ana.time(), budi.time(), MAX_DIFFERENCE);
        screen.run(8);
        assertFalse(dewi.inAd());
        assertTogether(START, true);
        assertEquals(0, ana.seeks + budi.seeks);
    }

    @Test
    void adOfTheLeaderDoesNotHoldUpTheOthers() {
        screen.run(20);
        Player leader = screen.players.stream().filter(p -> p.id.equals(screen.server.leader())).findFirst().orElseThrow();
        Player other = leader == ana ? budi : ana;
        double before = other.time();
        leader.showAd(15);
        screen.run(14);
        assertTrue(leader.inAd());
        assertNotEquals(leader.id, screen.server.leader());
        assertEquals(before + 14, other.time(), 0.2);
        assertEquals(0, other.seeks);
        screen.run(6);
        assertTogether(START, true);
        assertTrue(other.time() > before + 18);
    }

    @Test
    void pausingWhileAnotherPlayerSeesAnAd() {
        screen.run(20);
        budi.showAd(10);
        screen.run(2);
        ana.togglePlayback();
        screen.run(5);
        assertTrue(budi.inAd());
        assertFalse(citra.isPlaying());
        screen.run(8);
        assertTogether(START, false);
    }

    @Test
    void clickingAnAdAwayIsNotReported() {
        screen.run(20);
        budi.showAd(30);
        screen.run(5);
        budi.togglePlayback(); // The ad's own play button
        budi.togglePlayback();
        screen.run(1);
        budi.sync.onPlayerAction(screen.nowMs); // "Skip ad"
        budi.showAd(0);
        screen.run(6);
        assertEquals(0, screen.claims);
        assertTogether(START, true);
    }

    @Test
    void everyoneInAnAdAtOnce() {
        for (Player player : screen.players) {
            player.adSecondsOnLoad = 5 + 5 * player.latencyMs / 50.0;
        }
        screen.run(10);
        ana.click(NEXT);
        screen.run(40);
        assertTogether(NEXT, true);
        assertEquals(1, screen.navigations);
    }

    @Test
    void bufferingPlayerCatchesUp() {
        screen.run(20);
        citra.buffer(6);
        double before = ana.time();
        screen.run(12);
        assertTogether(START, true);
        assertEquals(before + 12, ana.time(), 1.7);
    }

    @Test
    void autoplayTakesEveryoneToTheSameNextVideo() {
        ana.autoplayNext = NEXT;
        budi.autoplayNext = OTHER;
        citra.autoplayNext = "https://www.youtube.com/watch?v=third";
        screen.run(10);
        ana.seek(290);
        screen.run(45);
        assertTogether(screen.server.url(), true);
        assertNotEquals(START, screen.server.url());
        assertTrue(screen.navigations <= 2, screen.navigations + " navigations");
        int navigations = screen.navigations;
        screen.run(60);
        assertEquals(navigations, screen.navigations);
        assertTogether(screen.server.url(), true);
    }

    @Test
    void finishedVideoStaysFinished() {
        screen.run(10);
        ana.seek(290);
        screen.run(60);
        assertTogether(START, false);
        assertEquals(1, screen.claims);
    }

    @Test
    void simultaneousNavigationsConvergeOnOne() {
        screen.run(10);
        ana.click(NEXT);
        citra.click(OTHER);
        screen.run(20);
        assertTogether(screen.server.url(), true);
        assertEquals(2, screen.navigations);
        assertEquals(NEXT, screen.server.url());
    }

    @Test
    void quickSuccessiveNavigationsKeepTheLastOne() {
        screen.run(10);
        citra.loadMs = 200;
        for (int i = 0; i < 8; i++) {
            citra.click("https://example.com/" + i);
            screen.run(0.55);
        }
        screen.run(20);
        assertTogether("https://example.com/7", true);
        assertEquals(9, citra.loads);
    }

    @Test
    void redirectsOfASharedPageAreNotNavigations() {
        screen.redirects.put("https://short.test/x", "https://long.test/y");
        screen.run(10);
        screen.redirects.put("https://geo.test/", "https://id.geo.test/");
        screen.server.setPage("https://geo.test/", null);
        for (Player player : screen.players) {
            player.mirror.mirrorPage(screen.server.revision(), "https://geo.test/", null);
        }
        screen.run(40);
        assertEquals(0, screen.navigations);
        for (Player player : screen.players) {
            assertEquals("https://id.geo.test/", player.address);
            assertEquals(2, player.loads);
            assertEquals(ana.time(), player.time(), MAX_DIFFERENCE);
        }
    }

    @Test
    void loginPagesStayPersonalUntilTheScreenMovesOn() {
        screen.run(10);
        budi.click("https://accounts.google.com/signin");
        screen.run(30);
        assertEquals(1, budi.personalPages);
        assertEquals("https://accounts.google.com/signin", budi.address);
        assertEquals(START, ana.address);
        assertEquals(0, screen.navigations);
        ana.click(NEXT);
        screen.run(10);
        assertTogether(NEXT, true);
    }

    @Test
    void rejectedNavigationIsUndone() {
        budi.mayNavigate = false;
        screen.run(20);
        budi.click(OTHER);
        screen.run(8);
        assertTogether(START, true);
        assertEquals(3, budi.loads);
        assertEquals(1, screen.navigations);
        assertEquals(0, ana.seeks + citra.seeks);
    }

    @Test
    void scrollingIsSharedWithoutEcho() {
        screen.run(10);
        ana.scroll(300);
        screen.run(0.5);
        ana.scroll(700);
        screen.run(3);
        assertEquals(700, budi.scrollY());
        assertEquals(700, citra.scrollY());
        assertEquals(2, screen.scrolls);

        Player dewi = screen.join("Dewi", 80);
        screen.run(5);
        assertEquals(700, dewi.scrollY());

        budi.click(NEXT);
        screen.run(10);
        screen.players.forEach(player -> assertEquals(0, player.scrollY(), player.name));
        assertEquals(2, screen.scrolls);
    }

    @Test
    void reloadReturnsToTheSamePosition() {
        screen.run(100);
        screen.players.forEach(Player::reload);
        screen.run(10);
        assertTogether(START, true);
        assertTrue(ana.time() > 95, "position " + ana.time());
        assertEquals(0, screen.navigations);
    }

    @Test
    void leaderLeavingTheWorldIsReplaced() {
        screen.run(20);
        Player leader = screen.players.stream().filter(p -> p.id.equals(screen.server.leader())).findFirst().orElseThrow();
        screen.players.remove(leader);
        ana = screen.players.getFirst();
        screen.run(20);
        assertNotEquals(leader.id, screen.server.leader());
        assertTogether(START, true);
        assertTrue(ana.time() > 37, "position " + ana.time());
    }

    @Test
    void pausedSingleplayerGameResumesWhereItStopped() {
        screen.players.clear();
        ana = screen.join("Ana", 0);
        screen.run(30);
        ana.paused = true;
        double before = ana.time();
        screen.run(60);
        ana.paused = false;
        screen.run(10);
        assertEquals(before + 10, ana.time(), 0.3);
        assertEquals(0, screen.navigations + screen.claims);
    }

    @Test
    void playerInThePauseMenuCatchesUpEvenIfTheOthersHaveLeft() {
        screen.run(20);
        ana.paused = true;
        screen.run(50);
        screen.players.remove(budi);
        screen.players.remove(citra);
        screen.run(10);
        assertTrue(ana.time() < 25);
        ana.paused = false;
        screen.run(5);
        assertTrue(ana.time() > 70, "position " + ana.time());
    }

    /** Whatever people do, everyone ends up together, and the mod goes quiet instead of echoing changes forever. */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20})
    void randomUseConverges(long seed) {
        Random random = new Random(seed);
        for (int i = 0; i < 40; i++) {
            Player player = screen.players.get(random.nextInt(3));
            switch (random.nextInt(6)) {
                case 0 -> player.click("https://www.youtube.com/watch?v=" + random.nextInt(5));
                case 1 -> player.togglePlayback();
                case 2 -> player.seek(random.nextInt(100));
                case 3 -> player.showAd(random.nextInt(15));
                case 4 -> player.buffer(random.nextInt(5));
                default -> player.scroll(random.nextInt(1000));
            }
            screen.run(random.nextDouble() * 4);
        }
        screen.run(30);
        if (!screen.server.media().playing()) {
            ana.togglePlayback();
            screen.run(5);
        }
        int events = screen.navigations + screen.claims + screen.scrolls;
        int loads = ana.loads + budi.loads + citra.loads;
        int seeks = ana.seeks + budi.seeks + citra.seeks;
        assertTogether(screen.server.url(), true);
        assertEquals(ana.scrollY(), budi.scrollY());
        assertEquals(ana.scrollY(), citra.scrollY());
        screen.run(60);
        assertTogether(screen.server.url(), true);
        assertEquals(events, screen.navigations + screen.claims + screen.scrolls);
        assertEquals(loads, ana.loads + budi.loads + citra.loads);
        assertEquals(seeks, ana.seeks + budi.seeks + citra.seeks);
    }
}

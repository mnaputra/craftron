package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.BrowserBudget.Candidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdaptivePerformanceTest {

    @ParameterizedTest
    @CsvSource({"0, 30", "15.99, 30", "16, 15", "39.99, 15", "40, 5", "80, 5", "80.01, 1", "500, 1"})
    void frameRateDropsByDistanceTier(double distance, int expectedFps) {
        assertEquals(expectedFps, AdaptiveFrameRate.forDistance(distance));
    }

    @Test
    void budgetKeepsNearestScreens() {
        assertEquals(Set.of("a", "b"), BrowserBudget.selectLive(List.of(
                new Candidate<>("c", 30, true, false),
                new Candidate<>("a", 5, true, false),
                new Candidate<>("b", 10, true, false)
        ), 2));
    }

    @Test
    void liveScreenIsOnlyReplacedByAClearlyNearerOne() {
        Candidate<String> live = new Candidate<>("live", 12, true, true);
        assertEquals(Set.of("live"), BrowserBudget.selectLive(List.of(live, new Candidate<>("new", 9, true, false)), 1));
        assertEquals(Set.of("new"), BrowserBudget.selectLive(List.of(live, new Candidate<>("new", 7, true, false)), 1));
    }

    @Test
    void poweredOffScreensYieldToPoweredOnes() {
        List<Candidate<String>> screens = List.of(
                new Candidate<>("off", 1, false, true),
                new Candidate<>("on", 50, true, false)
        );
        assertEquals(Set.of("on"), BrowserBudget.selectLive(screens, 1));
        assertEquals(Set.of("on", "off"), BrowserBudget.selectLive(screens, 2));
    }
}

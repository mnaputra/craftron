package io.github.mnaputra.craftron.videotron;

import java.util.Collection;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Picks which Videotrons may own a live Chromium instance under the client's memory budget.
 */
public final class BrowserBudget {
    /**
     * A screen must be this many blocks nearer than a live one to replace it, so walking between two
     * equidistant screens does not keep closing and reloading their pages.
     */
    static final double REPLACE_MARGIN = 4.0;

    private BrowserBudget() {}

    /**
     * @param live whether the screen currently owns a Chromium instance
     */
    public record Candidate<K>(K key, double distance, boolean powered, boolean live) {
        private double rank() {
            return live ? distance - REPLACE_MARGIN : distance;
        }
    }

    /**
     * Selects the nearest {@code maxLive} screens; powered-off screens only keep an instance if there is room left.
     */
    public static <K> Set<K> selectLive(Collection<Candidate<K>> candidates, int maxLive) {
        Comparator<Candidate<K>> poweredFirst = Comparator.comparing(c -> !c.powered());
        return candidates.stream()
                .sorted(poweredFirst.thenComparingDouble(Candidate::rank))
                .limit(Math.max(0, maxLive))
                .map(Candidate::key)
                .collect(Collectors.toSet());
    }
}

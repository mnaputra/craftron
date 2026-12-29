package io.github.mnaputra.craftron.browser;

/**
 * What a page is currently showing, as last reported by its own scripts.
 *
 * @param address URL in the address bar, including changes made without loading a new document
 * @param media   main video or audio of the page, or {@code null} if it has none
 * @param scrollX horizontal scroll position in CSS pixels
 * @param scrollY vertical scroll position in CSS pixels
 */
public record PageState(String address, MediaState media, int scrollX, int scrollY) {

    /**
     * @param playing     whether the element is playing (it may still be waiting for data, see {@code settled})
     * @param settled     whether {@code timeSeconds} is meaningful: the content has loaded and is not buffering or seeking
     * @param adShowing   whether the player is showing an advertisement instead of the content
     * @param timeSeconds position at {@code observedNanos}
     * @param duration    length in seconds; infinite for streams without an end
     * @param rate        playback speed
     * @param changes     counts plays, pauses, seeks and speed changes that Craftron did not cause itself
     */
    public record MediaState(
            boolean playing,
            boolean settled,
            boolean adShowing,
            double timeSeconds,
            double duration,
            double rate,
            int changes,
            long observedNanos
    ) {
        /** Position now, assuming the element kept playing since it was observed. */
        public double timeAt(long nowNanos) {
            return playing && settled
                    ? Math.min(duration, timeSeconds + Math.max(0L, nowNanos - observedNanos) / 1e9 * rate)
                    : timeSeconds;
        }
    }
}

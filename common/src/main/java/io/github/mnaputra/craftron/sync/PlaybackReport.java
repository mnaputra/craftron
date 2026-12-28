package io.github.mnaputra.craftron.sync;

/**
 * What one client tells the server about the main media of a shared screen.
 *
 * @param revision page revision the report belongs to
 */
public record PlaybackReport(int revision, Kind kind, boolean playing, double timeSeconds, double rate) {
    public static final double MAX_TIME_SECONDS = 1e9;
    public static final double MIN_RATE = 0.25;
    public static final double MAX_RATE = 4.0;

    public enum Kind {
        /** Periodic position of the client carrying the playback state, or of one offering to. */
        HEARTBEAT,
        /** The player pressed play or pause, or moved the position. */
        CLAIM,
        /** This client cannot carry the playback state for now, e.g. because it is showing an ad. */
        YIELD;

        public static Kind byOrdinal(int ordinal) {
            Kind[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : HEARTBEAT;
        }
    }

    public PlaybackReport {
        timeSeconds = finiteOr(timeSeconds, 0, 0, MAX_TIME_SECONDS);
        rate = finiteOr(rate, 1, MIN_RATE, MAX_RATE);
    }

    private static double finiteOr(double value, double fallback, double min, double max) {
        return Double.isFinite(value) ? Math.clamp(value, min, max) : fallback;
    }
}

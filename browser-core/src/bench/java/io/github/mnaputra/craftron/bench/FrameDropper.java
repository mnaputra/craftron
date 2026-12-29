package io.github.mnaputra.craftron.bench;

import java.util.random.RandomGenerator;

/** Drops a share of the frames between keyframes, like a relay does for a slow viewer. */
final class FrameDropper {
    enum Policy {
        NONE,
        /** Any frame but keyframes. */
        ANY_DELTA,
        /** Only frames no other frame depends on. */
        UPPER_LAYER
    }

    private final Policy policy;
    private final double share;
    private final RandomGenerator random;
    private double owed;
    private long seen;
    private long dropped;

    /** @param share of all frames without keyframes, 0 to 1 */
    FrameDropper(Policy policy, double share, RandomGenerator random) {
        this.policy = policy;
        this.share = share;
        this.random = random;
    }

    boolean drops(boolean keyframe, int layer) {
        if (keyframe || policy == Policy.NONE) {
            return false;
        }
        seen++;
        boolean drop;
        if (policy == Policy.ANY_DELTA) {
            drop = random.nextDouble() < share;
        } else {
            owed += share;
            drop = layer > 0 && owed >= 1;
            if (drop) {
                owed--;
            }
        }
        if (drop) {
            dropped++;
        }
        return drop;
    }

    double droppedShare() {
        return seen == 0 ? 0 : (double) dropped / seen;
    }
}

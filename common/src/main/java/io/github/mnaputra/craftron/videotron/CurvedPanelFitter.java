package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns and shapes a curved panel so that it continues the panels beside it, much like stairs form corners.
 */
public final class CurvedPanelFitter {

    public interface Surroundings {
        /** @return shape of the wall panel at a position, or {@code null} if there is none */
        PanelProfile panelAt(IntPos pos);

        /** Whether a screen can be seen through this position. */
        boolean isOpen(IntPos pos);
    }

    private enum Bend { NONE, TOWARDS_VIEWER, STRAIGHT, AWAY_FROM_VIEWER }

    private CurvedPanelFitter() {}

    /**
     * Chooses the shape of a new panel. It continues as many neighbors as it can; if there are none, it takes after the
     * panel below or above, or else bulges towards the player.
     *
     * @param viewer facing for which the player stands on the diagonal the panel is seen from
     * @param sharp  whether to make a corner with an edge instead of a round one; panels in a column stay alike
     */
    public static PanelProfile place(Surroundings surroundings, IntPos pos, FaceBasis viewer, boolean sharp) {
        PanelProfile stacked = curvedAt(surroundings, new IntPos(pos.x(), pos.y() - 1, pos.z()));
        if (stacked == null) {
            stacked = curvedAt(surroundings, new IntPos(pos.x(), pos.y() + 1, pos.z()));
        }
        Shape style = stacked != null ? stacked.shape() : sharp ? Shape.OUTER_CORNER : Shape.OUTER_CURVE;

        List<PanelProfile> candidates = new ArrayList<>();
        if (stacked != null) {
            candidates.add(stacked);
        }
        candidates.add(new PanelProfile(Shape.SLANT, viewer));
        candidates.addAll(everyDirection(Shape.SLANT));
        candidates.addAll(everyDirection(Shape.INNER_CORNER));

        PanelProfile best = null;
        int bestScore = 1;
        for (PanelProfile candidate : candidates) {
            int score = countNeighbors(surroundings, pos, candidate) * 2 + (isVisible(surroundings, pos, candidate) ? 1 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        if (best == null) {
            best = new PanelProfile(Shape.SLANT, stacked != null ? stacked.facing() : viewer);
        }
        return shaped(surroundings, pos, best, style);
    }

    /**
     * Adapts a panel after something beside it changed. It only turns if that continues more neighbors than before.
     */
    public static PanelProfile refit(Surroundings surroundings, IntPos pos, PanelProfile current) {
        PanelProfile best = current;
        int bestCount = countNeighbors(surroundings, pos, current);
        if (bestCount == 0 && current.shape() == Shape.INNER_CORNER) {
            best = new PanelProfile(Shape.OUTER_CURVE, current.facing()); // An inner corner shows nothing by itself
        }
        List<PanelProfile> candidates = new ArrayList<>(everyDirection(Shape.SLANT));
        candidates.addAll(everyDirection(Shape.INNER_CORNER));
        for (PanelProfile candidate : candidates) {
            int count = countNeighbors(surroundings, pos, candidate);
            if (count > bestCount) {
                bestCount = count;
                best = candidate;
            }
        }
        return shaped(surroundings, pos, best, current.shape());
    }

    private static List<PanelProfile> everyDirection(Shape shape) {
        List<PanelProfile> profiles = new ArrayList<>();
        for (FaceBasis facing : PanelProfile.facings()) {
            profiles.add(new PanelProfile(shape, facing));
        }
        return profiles;
    }

    private static PanelProfile curvedAt(Surroundings surroundings, IntPos pos) {
        PanelProfile profile = surroundings.panelAt(pos);
        return profile == null || profile.shape() == Shape.FLAT ? null : profile;
    }

    private static int countNeighbors(Surroundings surroundings, IntPos pos, PanelProfile profile) {
        return (neighbor(surroundings, pos, profile, true) != null ? 1 : 0)
                + (neighbor(surroundings, pos, profile, false) != null ? 1 : 0);
    }

    /** The panel this one would continue on its left or right. */
    private static PanelProfile neighbor(Surroundings surroundings, IntPos pos, PanelProfile profile, boolean left) {
        PanelProfile best = null;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                IntPos otherPos = new IntPos(pos.x() + dx, pos.y(), pos.z() + dz);
                PanelProfile other = dx == 0 && dz == 0 ? null : surroundings.panelAt(otherPos);
                if (other != null
                        && (left ? CurvedMultiblockSolver.joins(otherPos, other, pos, profile)
                                : CurvedMultiblockSolver.joins(pos, profile, otherPos, other))
                        && (best == null || CurvedMultiblockSolver.bendRank(other, profile)
                                < CurvedMultiblockSolver.bendRank(best, profile))) {
                    best = other;
                }
            }
        }
        return best;
    }

    /** Whether nothing solid stands right in front of the panel. */
    private static boolean isVisible(Surroundings surroundings, IntPos pos, PanelProfile profile) {
        FaceBasis facing = profile.facing();
        if (profile.shape() == Shape.INNER_CORNER) {
            return surroundings.isOpen(new IntPos(
                    pos.x() + facing.nx + facing.rx, pos.y(), pos.z() + facing.nz + facing.rz));
        }
        return surroundings.isOpen(new IntPos(pos.x() + facing.nx, pos.y(), pos.z() + facing.nz))
                && surroundings.isOpen(new IntPos(pos.x() + facing.rx, pos.y(), pos.z() + facing.rz));
    }

    /**
     * Gives a diagonal panel the shape that runs most smoothly into its neighbors.
     *
     * @param style shape it had or was asked to have
     */
    private static PanelProfile shaped(Surroundings surroundings, IntPos pos, PanelProfile profile, Shape style) {
        if (profile.shape() == Shape.INNER_CORNER) {
            return profile;
        }
        Bend left = bend(neighbor(surroundings, pos, profile, true), profile);
        Bend right = bend(profile, neighbor(surroundings, pos, profile, false));
        Shape shape;
        if (left == Bend.NONE && right == Bend.NONE) {
            shape = style.isDiagonal() ? style : Shape.OUTER_CURVE;
        } else if (isOnly(Bend.AWAY_FROM_VIEWER, left, right)) {
            shape = style == Shape.OUTER_CORNER ? Shape.OUTER_CORNER : Shape.OUTER_CURVE;
        } else if (isOnly(Bend.TOWARDS_VIEWER, left, right)) {
            shape = Shape.INNER_CURVE;
        } else {
            shape = Shape.SLANT;
        }
        return new PanelProfile(shape, profile.facing());
    }

    private static boolean isOnly(Bend bend, Bend left, Bend right) {
        return (left == bend || left == Bend.NONE) && (right == bend || right == Bend.NONE);
    }

    private static Bend bend(PanelProfile left, PanelProfile right) {
        if (left == null || right == null) {
            return Bend.NONE;
        }
        int cross = CurvedMultiblockSolver.headingX(left) * CurvedMultiblockSolver.headingZ(right)
                - CurvedMultiblockSolver.headingZ(left) * CurvedMultiblockSolver.headingX(right);
        return cross == 0 ? Bend.STRAIGHT : cross < 0 ? Bend.AWAY_FROM_VIEWER : Bend.TOWARDS_VIEWER;
    }
}

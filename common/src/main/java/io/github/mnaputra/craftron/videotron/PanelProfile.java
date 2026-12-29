package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the glowing surface of one wall panel runs through its block, seen from above.
 * <p>
 * The surface is a path from the viewer's left to the viewer's right between corners of the block, so panels whose
 * paths meet at a corner form one continuous screen. Paths are given in local coordinates from 0 to 1: {@code u} to
 * the right of {@code facing}, {@code w} towards {@code facing}. Every shape but {@link Shape#FLAT} is seen from the
 * diagonal between {@code facing} and its right.
 *
 * @param facing a wall direction, never {@link FaceBasis#UP} or {@link FaceBasis#DOWN}
 */
public record PanelProfile(Shape shape, FaceBasis facing) {
    /** Flat pieces per quarter circle; the block models are made of the same pieces. */
    public static final int CURVE_SEGMENTS = 8;

    private static final FaceBasis[] FACINGS = {FaceBasis.NORTH, FaceBasis.EAST, FaceBasis.SOUTH, FaceBasis.WEST};

    /** Screens are saved with the ordinals, so new shapes go to the end. */
    public enum Shape {
        /** The front of an ordinary panel. */
        FLAT,
        /** Quarter circle bulging towards the viewer. */
        OUTER_CURVE,
        /** Two faces of the block around a sharp edge. */
        OUTER_CORNER,
        /** Straight at 45 degrees; rows of these form wide curves. */
        SLANT,
        /** Quarter circle hollowed out of the block. */
        INNER_CURVE,
        /** Fills the corner between two flat walls whose surfaces already touch, so it shows nothing itself. */
        INNER_CORNER;

        /** Whether the path crosses the block from its left to its right corner. */
        public boolean isDiagonal() {
            return this != FLAT && this != INNER_CORNER;
        }
    }

    public record Point(double u, double w) {}

    public PanelProfile {
        if (facing.uy != 1) {
            throw new IllegalArgumentException("Not a wall: " + facing);
        }
    }

    public static PanelProfile flat(FaceBasis facing) {
        return new PanelProfile(Shape.FLAT, facing);
    }

    /** @return the four directions a panel on a wall can face */
    public static FaceBasis[] facings() {
        return FACINGS.clone();
    }

    /** Points of the path from left to right, with straight lines between them. */
    public List<Point> path() {
        return path(CURVE_SEGMENTS);
    }

    /**
     * @param curveSegments number of straight lines per quarter circle
     */
    public List<Point> path(int curveSegments) {
        return switch (shape) {
            case FLAT -> List.of(new Point(0, 1), new Point(1, 1));
            case OUTER_CORNER -> List.of(new Point(0, 1), new Point(1, 1), new Point(1, 0));
            case SLANT -> List.of(new Point(0, 1), new Point(1, 0));
            case INNER_CORNER -> List.of(new Point(1, 1));
            case OUTER_CURVE, INNER_CURVE -> {
                List<Point> points = new ArrayList<>(curveSegments + 1);
                points.add(new Point(0, 1));
                for (int i = 1; i < curveSegments; i++) {
                    double angle = Math.PI / 2 * i / curveSegments;
                    points.add(shape == Shape.OUTER_CURVE
                            ? new Point(Math.sin(angle), Math.cos(angle))
                            : new Point(1 - Math.cos(angle), 1 - Math.sin(angle)));
                }
                points.add(new Point(1, 0));
                yield points;
            }
        };
    }

    /** World X of a local point relative to the block's lowest corner. */
    public double worldX(Point point) {
        return 0.5 + facing.rx * (point.u() - 0.5) + facing.nx * (point.w() - 0.5);
    }

    /** World Z of a local point relative to the block's lowest corner. */
    public double worldZ(Point point) {
        return 0.5 + facing.rz * (point.u() - 0.5) + facing.nz * (point.w() - 0.5);
    }

    int leftX() {
        return (int) worldX(leftEnd());
    }

    int leftZ() {
        return (int) worldZ(leftEnd());
    }

    int rightX() {
        return (int) worldX(rightEnd());
    }

    int rightZ() {
        return (int) worldZ(rightEnd());
    }

    private Point leftEnd() {
        return shape == Shape.INNER_CORNER ? new Point(1, 1) : new Point(0, 1);
    }

    private Point rightEnd() {
        return shape.isDiagonal() ? new Point(1, 0) : new Point(1, 1);
    }

    /** Compact form for saved screens; see {@link #fromCode}. */
    public int code() {
        int side = 0;
        while (FACINGS[side] != facing) {
            side++;
        }
        return shape.ordinal() * FACINGS.length + side;
    }

    /**
     * @return {@code null} for a number that is not a {@link #code()}
     */
    public static PanelProfile fromCode(int code) {
        Shape[] shapes = Shape.values();
        if (code < 0 || code >= shapes.length * FACINGS.length) {
            return null;
        }
        return new PanelProfile(shapes[code / FACINGS.length], FACINGS[code % FACINGS.length]);
    }
}

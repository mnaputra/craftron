package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.PanelProfile.Point;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-math world placement of a Videotron's glowing surface: one rectangle for flat screens, or upright rectangles
 * side by side for screens that bend around corners and curves. Positions on the surface are given as {@code s} blocks
 * along it from the viewer's left and {@code t} blocks up from the bottom.
 */
public final class ScreenPlacement {

    public record Vector(double x, double y, double z) {
        public Vector plus(Vector other) {
            return new Vector(x + other.x, y + other.y, z + other.z);
        }

        public Vector minus(Vector other) {
            return new Vector(x - other.x, y - other.y, z - other.z);
        }

        public Vector times(double factor) {
            return new Vector(x * factor, y * factor, z * factor);
        }

        public double dot(Vector other) {
            return x * other.x + y * other.y + z * other.z;
        }

        public double length() {
            return Math.sqrt(dot(this));
        }
    }

    /**
     * One flat piece of the surface. {@code right}, {@code up} and {@code normal} have length 1.
     *
     * @param origin     bottom left corner
     * @param opposite   bottom right corner, exactly the {@code origin} of the next piece
     * @param start      {@code s} of the left edge
     * @param width      length along the surface
     * @param u0         horizontal texture coordinate of the left edge
     * @param u1         horizontal texture coordinate of the right edge
     * @param leftMiter  how far the left edge moves when the surface is raised by one block, so that raised pieces
     *                   still meet
     * @param rightMiter the same for the right edge
     */
    public record Facet(
            Vector origin, Vector opposite, Vector right, Vector up, Vector normal,
            double start, double width, double u0, double u1,
            Vector leftMiter, Vector rightMiter
    ) {
        public double end() {
            return start + width;
        }

        /**
         * @param raised distance in front of the surface
         */
        public Vector point(double s, double t, double raised) {
            if (s == start) {
                return raised(origin, t, leftMiter, raised);
            }
            if (s == end()) {
                return raised(opposite, t, rightMiter, raised);
            }
            return raised(origin.plus(right.times(s - start)), t, normal, raised);
        }

        private Vector raised(Vector bottom, double t, Vector direction, double distance) {
            return bottom.plus(up.times(t)).plus(direction.times(distance));
        }
    }

    private final List<Facet> facets;
    private final double length;
    private final double height;
    private final boolean closed;
    private final Vector center;

    private ScreenPlacement(List<Facet> facets, double length, double height, boolean closed) {
        this.facets = List.copyOf(facets);
        this.length = length;
        this.height = height;
        this.closed = closed;
        Vector sum = new Vector(0, 0, 0);
        for (Facet facet : facets) {
            sum = sum.plus(facet.point(facet.start() + facet.width() / 2, height / 2, 0).times(facet.width() / length));
        }
        this.center = sum;
    }

    /** A flat screen on any of the 6 faces, anchored at its bottom left panel. */
    public static ScreenPlacement of(IntPos controllerPos, FaceBasis basis, int widthBlocks, int heightBlocks) {
        double width = Math.max(1, widthBlocks);
        Vector normal = new Vector(basis.nx, basis.ny, basis.nz);
        Vector origin = new Vector(
                controllerPos.x() + 0.5 + (basis.nx - basis.rx - basis.ux) * 0.5,
                controllerPos.y() + 0.5 + (basis.ny - basis.ry - basis.uy) * 0.5,
                controllerPos.z() + 0.5 + (basis.nz - basis.rz - basis.uz) * 0.5
        );
        Vector right = new Vector(basis.rx, basis.ry, basis.rz);
        Facet facet = new Facet(
                origin, origin.plus(right.times(width)), right, new Vector(basis.ux, basis.uy, basis.uz), normal,
                0, width, 0, 1, normal, normal);
        return new ScreenPlacement(List.of(facet), width, Math.max(1, heightBlocks), false);
    }

    /**
     * A screen on walls whose columns continue each other, see {@link CurvedMultiblockSolver#joins}.
     *
     * @param controllerPos lowest panel of the first column
     * @param columns       shape of each column from left to right
     */
    public static ScreenPlacement of(IntPos controllerPos, List<PanelProfile> columns, int heightBlocks) {
        List<IntPos> cells = CurvedMultiblockSolver.cells(controllerPos, columns);
        List<Vector> path = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            PanelProfile profile = columns.get(i);
            IntPos cell = cells.get(i);
            for (Point point : profile.path()) {
                Vector next = new Vector(cell.x() + profile.worldX(point), cell.y(), cell.z() + profile.worldZ(point));
                if (path.isEmpty() || next.minus(path.getLast()).length() > 1.0e-6) { // Columns share their ends
                    path.add(next);
                }
            }
        }
        if (path.size() < 2) { // Only an inner corner, which has no surface of its own
            return of(controllerPos, columns.getFirst().facing(), 1, heightBlocks);
        }
        int last = columns.size() - 1;
        boolean closed = last > 0 && CurvedMultiblockSolver.joins(
                cells.get(last), columns.get(last), cells.getFirst(), columns.getFirst());
        return along(path, Math.max(1, heightBlocks), closed);
    }

    private static ScreenPlacement along(List<Vector> path, double height, boolean closed) {
        int count = path.size() - 1;
        double[] starts = new double[count + 1];
        Vector[] rights = new Vector[count];
        Vector[] normals = new Vector[count];
        for (int i = 0; i < count; i++) {
            Vector step = path.get(i + 1).minus(path.get(i));
            double width = step.length();
            starts[i + 1] = starts[i] + width;
            rights[i] = step.times(1 / width);
            normals[i] = new Vector(-rights[i].z(), 0, rights[i].x()); // right x up
        }
        double length = starts[count];
        Vector up = new Vector(0, 1, 0);
        List<Facet> facets = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Vector before = i > 0 ? normals[i - 1] : closed ? normals[count - 1] : normals[i];
            Vector after = i < count - 1 ? normals[i + 1] : closed ? normals[0] : normals[i];
            facets.add(new Facet(
                    path.get(i), path.get(i + 1), rights[i], up, normals[i],
                    starts[i], starts[i + 1] - starts[i], starts[i] / length, starts[i + 1] / length,
                    miter(before, normals[i]), miter(normals[i], after)));
        }
        return new ScreenPlacement(facets, length, height, closed);
    }

    private static Vector miter(Vector a, Vector b) {
        return a.plus(b).times(1 / (1 + a.dot(b)));
    }

    /** Pieces from left to right. */
    public List<Facet> facets() {
        return facets;
    }

    /** Length along the surface in blocks. */
    public double length() {
        return length;
    }

    public double height() {
        return height;
    }

    /** Whether the right edge meets the left edge, as on a pillar. */
    public boolean closed() {
        return closed;
    }

    public double centerX() {
        return center.x();
    }

    public double centerY() {
        return center.y();
    }

    public double centerZ() {
        return center.z();
    }

    /**
     * Distance to the nearest point of the screen, so standing beside one edge of a wide wall counts as close.
     */
    public double distanceTo(double x, double y, double z) {
        Vector point = new Vector(x, y, z);
        double nearest = Double.MAX_VALUE;
        for (Facet facet : facets) {
            Vector offset = point.minus(facet.origin());
            double s = offset.dot(facet.right());
            double t = offset.dot(facet.up());
            double n = offset.dot(facet.normal());
            double ds = s - Math.clamp(s, 0.0, facet.width());
            double dt = t - Math.clamp(t, 0.0, height);
            nearest = Math.min(nearest, ds * ds + dt * dt + n * n);
        }
        return Math.sqrt(nearest);
    }

    /**
     * Whether every corner of every piece lies behind the camera plane, meaning no part can be visible at any FOV.
     */
    public boolean isEntirelyBehind(
            double eyeX, double eyeY, double eyeZ,
            double forwardX, double forwardY, double forwardZ
    ) {
        Vector eye = new Vector(eyeX, eyeY, eyeZ);
        Vector forward = new Vector(forwardX, forwardY, forwardZ);
        for (Facet facet : facets) {
            for (int corner = 0; corner < 4; corner++) {
                double s = (corner & 1) == 0 ? facet.start() : facet.end();
                double t = corner < 2 ? 0 : height;
                if (facet.point(s, t, 0).minus(eye).dot(forward) >= 0.0) {
                    return false;
                }
            }
        }
        return true;
    }
}

package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Unrolls walls that bend around corners and curves into strips: columns of panels in order from the viewer's left to
 * the viewer's right. An unrolled strip is an ordinary flat wall of positions {@code (s, y)}, which
 * {@link MultiblockSolver} then divides into rectangular screens.
 */
public final class CurvedMultiblockSolver {
    private static final Comparator<Column> COLUMN_ORDER = Comparator.comparingInt(Column::x)
            .thenComparingInt(Column::z)
            .thenComparingInt(column -> column.profile().code());

    private CurvedMultiblockSolver() {}

    /**
     * One screen.
     *
     * @param controllerPos lowest panel of the first column
     * @param columns       shape of every column from left to right
     */
    public record SolvedStrip(IntPos controllerPos, List<PanelProfile> columns, int height, List<IntPos> members) {
        public int width() {
            return columns.size();
        }

        /** Whether this is an ordinary rectangle of flat panels. */
        public boolean isFlat() {
            return columns.stream().allMatch(column -> column.shape() == Shape.FLAT);
        }

        /** Quads, normals and texture coordinates of the surface. */
        public ScreenPlacement placement() {
            return ScreenPlacement.of(controllerPos, columns, height);
        }
    }

    private record Column(int x, int z, PanelProfile profile) {
        private IntPos at(int y) {
            return new IntPos(x, y, z);
        }
    }

    private record Link(Column left, Column right, int commonRows) {}

    /**
     * Whether the screen can continue from panel {@code a} to its right on panel {@code b}. Two flat panels only
     * continue each other in a straight line; going around a corner takes a curved panel.
     */
    public static boolean joins(IntPos a, PanelProfile left, IntPos b, PanelProfile right) {
        if (a.y() != b.y()
                || a.x() + left.rightX() != b.x() + right.leftX()
                || a.z() + left.rightZ() != b.z() + right.leftZ()) {
            return false;
        }
        if (right.shape() == Shape.INNER_CORNER) {
            return left.shape() == Shape.FLAT && isWallOfCorner(b, right, a, left.facing(), true);
        }
        if (left.shape() == Shape.INNER_CORNER) {
            return right.shape() == Shape.FLAT && isWallOfCorner(a, left, b, right.facing(), false);
        }
        if (left.shape() == Shape.FLAT && right.shape() == Shape.FLAT) {
            return left.facing() == right.facing();
        }
        // Beyond a right angle the surfaces would face each other
        return headingX(left) * headingX(right) + headingZ(left) * headingZ(right) >= 0;
    }

    /** The left wall stands in front of the corner's facing, the right one beside it, and both look past the corner. */
    private static boolean isWallOfCorner(IntPos corner, PanelProfile profile, IntPos wall, FaceBasis wallFacing, boolean leftWall) {
        FaceBasis facing = profile.facing();
        int dx = wall.x() - corner.x();
        int dz = wall.z() - corner.z();
        return leftWall
                ? dx == facing.nx && dz == facing.nz && wallFacing.nx == facing.rx && wallFacing.nz == facing.rz
                : dx == facing.rx && dz == facing.rz && wallFacing == facing;
    }

    static int headingX(PanelProfile profile) {
        return profile.rightX() - profile.leftX();
    }

    static int headingZ(PanelProfile profile) {
        return profile.rightZ() - profile.leftZ();
    }

    /**
     * Positions of consecutive columns, which follow from the position of the first one because their ends meet.
     */
    public static List<IntPos> cells(IntPos first, List<PanelProfile> columns) {
        List<IntPos> cells = new ArrayList<>(columns.size());
        IntPos cell = first;
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                PanelProfile previous = columns.get(i - 1);
                PanelProfile next = columns.get(i);
                cell = new IntPos(
                        cell.x() + previous.rightX() - next.leftX(),
                        cell.y(),
                        cell.z() + previous.rightZ() - next.leftZ());
            }
            cells.add(cell);
        }
        return cells;
    }

    /**
     * Divides connected wall panels into screens.
     *
     * @param maxWidth  most columns per screen
     * @param maxHeight most panels per column
     * @param seam      panel at which to start a screen that goes all the way around, or {@code null}
     */
    public static List<SolvedStrip> solve(Map<IntPos, PanelProfile> panels, int maxWidth, int maxHeight, IntPos seam) {
        Map<Column, TreeSet<Integer>> columns = new HashMap<>();
        panels.forEach((pos, profile) ->
                columns.computeIfAbsent(new Column(pos.x(), pos.z(), profile), key -> new TreeSet<>()).add(pos.y()));

        List<SolvedStrip> screens = new ArrayList<>();
        for (List<Column> strip : orderIntoStrips(columns, seam)) {
            Set<IntPos> unrolled = new HashSet<>();
            for (int s = 0; s < strip.size(); s++) {
                for (int y : columns.get(strip.get(s))) {
                    unrolled.add(new IntPos(s, y, 0));
                }
            }
            for (SolvedScreen screen : MultiblockSolver.partitionScreens(FaceBasis.SOUTH, unrolled, maxWidth, maxHeight)) {
                int start = screen.controllerPos().x();
                screens.add(new SolvedStrip(
                        strip.get(start).at(screen.controllerPos().y()),
                        strip.subList(start, start + screen.width()).stream().map(Column::profile).toList(),
                        screen.height(),
                        screen.members().stream().map(member -> strip.get(member.x()).at(member.y())).toList()
                ));
            }
        }
        return screens;
    }

    private static List<List<Column>> orderIntoStrips(Map<Column, TreeSet<Integer>> columns, IntPos seam) {
        Map<Column, Column> next = new HashMap<>();
        Map<Column, Column> previous = new HashMap<>();
        for (Link link : possibleLinks(columns)) {
            if (!next.containsKey(link.left()) && !previous.containsKey(link.right())) {
                next.put(link.left(), link.right());
                previous.put(link.right(), link.left());
            }
        }

        List<Column> starts = new ArrayList<>(columns.keySet());
        starts.sort(Comparator.<Column>comparingInt(column -> previous.containsKey(column) ? 1 : 0)
                .thenComparingInt(column -> seam != null && column.x() == seam.x() && column.z() == seam.z() ? 0 : 1)
                .thenComparing(COLUMN_ORDER));

        List<List<Column>> strips = new ArrayList<>();
        Set<Column> done = new HashSet<>();
        for (Column start : starts) {
            List<Column> strip = new ArrayList<>();
            for (Column column = start; column != null && done.add(column); column = next.get(column)) {
                strip.add(column);
            }
            if (!strip.isEmpty()) {
                strips.add(strip);
            }
        }
        return strips;
    }

    /**
     * Where several columns could continue a strip, the one beside most of its panels does. Curved panels come first
     * among equals, because they were put there to bend the wall.
     */
    private static List<Link> possibleLinks(Map<Column, TreeSet<Integer>> columns) {
        Map<Long, List<Column>> byCell = new HashMap<>();
        for (Column column : columns.keySet()) {
            byCell.computeIfAbsent(cellKey(column.x(), column.z()), key -> new ArrayList<>()).add(column);
        }
        List<Link> links = new ArrayList<>();
        for (Column left : columns.keySet()) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (Column right : byCell.getOrDefault(cellKey(left.x() + dx, left.z() + dz), List.of())) {
                        if (joins(left.at(0), left.profile(), right.at(0), right.profile())) {
                            Set<Integer> common = new HashSet<>(columns.get(left));
                            common.retainAll(columns.get(right));
                            if (!common.isEmpty()) {
                                links.add(new Link(left, right, common.size()));
                            }
                        }
                    }
                }
            }
        }
        links.sort(Comparator.comparingInt((Link link) -> -link.commonRows())
                .thenComparingInt(link -> bendRank(link.left().profile(), link.right().profile()))
                .thenComparing(Link::left, COLUMN_ORDER)
                .thenComparing(Link::right, COLUMN_ORDER));
        return links;
    }

    /** Lower comes first. */
    static int bendRank(PanelProfile left, PanelProfile right) {
        return (left.shape() == Shape.FLAT ? 1 : 0) + (right.shape() == Shape.FLAT ? 1 : 0);
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}

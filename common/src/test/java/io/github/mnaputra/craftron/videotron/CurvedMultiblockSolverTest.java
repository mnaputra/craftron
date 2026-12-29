package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.CurvedMultiblockSolver.SolvedStrip;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Facet;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Vector;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurvedMultiblockSolverTest {
    private static final double QUARTER_CIRCLE = quarterCircleLength();
    private static final PanelProfile SOUTH = PanelProfile.flat(FaceBasis.SOUTH);
    private static final PanelProfile EAST = PanelProfile.flat(FaceBasis.EAST);
    private static final PanelProfile WEST = PanelProfile.flat(FaceBasis.WEST);

    private static double quarterCircleLength() {
        return PanelProfile.CURVE_SEGMENTS * 2 * Math.sin(Math.PI / 4 / PanelProfile.CURVE_SEGMENTS);
    }

    /** A building seen from the south: wall (x 0..3, z 0), corner (4, 0), and a wall going back along x = 4. */
    private static Map<IntPos, PanelProfile> outerCorner(Shape corner, int height) {
        Map<IntPos, PanelProfile> panels = new HashMap<>();
        for (int y = 0; y < height; y++) {
            for (int i = 0; i < 4; i++) {
                panels.put(new IntPos(i, y, 0), SOUTH);
                panels.put(new IntPos(4, y, -1 - i), EAST);
            }
            panels.put(new IntPos(4, y, 0), new PanelProfile(corner, FaceBasis.SOUTH));
        }
        return panels;
    }

    private static List<SolvedStrip> solve(Map<IntPos, PanelProfile> panels) {
        return CurvedMultiblockSolver.solve(panels, MultiblockSolver.MAX_WIDTH, MultiblockSolver.MAX_HEIGHT, null);
    }

    private static SolvedStrip solveOne(Map<IntPos, PanelProfile> panels) {
        List<SolvedStrip> strips = solve(panels);
        assertEquals(1, strips.size(), strips.toString());
        assertEquals(panels.keySet(), new HashSet<>(strips.getFirst().members()));
        return strips.getFirst();
    }

    /** What must hold for every surface: no gaps, no jumps in the picture, and nothing mirrored. */
    private static void assertContinuous(ScreenPlacement placement) {
        List<Facet> facets = placement.facets();
        assertEquals(0, facets.getFirst().u0(), 1e-9);
        assertEquals(1, facets.getLast().u1(), 1e-9);
        double s = 0;
        for (int i = 0; i < facets.size(); i++) {
            Facet facet = facets.get(i);
            assertEquals(s, facet.start(), 1e-9);
            assertEquals(facet.start() / placement.length(), facet.u0(), 1e-9);
            assertEquals(facet.end() / placement.length(), facet.u1(), 1e-9);
            assertEquals(facet.width(), facet.opposite().minus(facet.origin()).length(), 1e-9);
            assertRightHanded(facet);
            if (i > 0) {
                assertEquals(facets.get(i - 1).opposite(), facet.origin());
                assertEquals(facets.get(i - 1).u1(), facet.u0(), 1e-9);
                assertEquals(facets.get(i - 1).point(facets.get(i - 1).end(), 0.5, 0.01),
                        facet.point(facet.start(), 0.5, 0.01), "Raised layers must not have gaps either");
            }
            s = facet.end();
        }
        assertEquals(placement.length(), s, 1e-9);
    }

    private static void assertRightHanded(Facet facet) {
        Vector r = facet.right();
        Vector u = facet.up();
        Vector n = facet.normal();
        assertEquals(n.x(), r.y() * u.z() - r.z() * u.y(), 1e-9);
        assertEquals(n.y(), r.z() * u.x() - r.x() * u.z(), 1e-9);
        assertEquals(n.z(), r.x() * u.y() - r.y() * u.x(), 1e-9);
        assertEquals(1, n.length(), 1e-9);
    }

    private static void assertVector(double x, double y, double z, Vector actual) {
        assertEquals(x, actual.x(), 1e-9, actual.toString());
        assertEquals(y, actual.y(), 1e-9, actual.toString());
        assertEquals(z, actual.z(), 1e-9, actual.toString());
    }

    @Test
    void straightWallsMatchTheFlatSolver() {
        // An L-shaped wall, which does not fit into one rectangle
        Map<IntPos, PanelProfile> panels = new HashMap<>();
        for (FaceBasis facing : PanelProfile.facings()) {
            panels.clear();
            for (int s = 0; s < 6; s++) {
                for (int y = 0; y < (s < 4 ? 3 : 1); y++) {
                    panels.put(facing.offset(new IntPos(7, 60, -3), s, y), PanelProfile.flat(facing));
                }
            }
            Set<SolvedScreen> expected = new HashSet<>(MultiblockSolver.partitionScreens(facing, panels.keySet()));
            Set<SolvedScreen> actual = new HashSet<>();
            for (SolvedStrip strip : solve(panels)) {
                assertTrue(strip.isFlat());
                actual.add(new SolvedScreen(strip.controllerPos(), facing, strip.width(), strip.height(), strip.members()));
                assertEquals(ScreenPlacement.of(strip.controllerPos(), facing, strip.width(), strip.height()).centerX(),
                        strip.placement().centerX(), 1e-9);
            }
            assertEquals(expected, actual, facing.toString());
        }
    }

    @Test
    void sharpOuterCornerWrapsAroundABuilding() {
        SolvedStrip strip = solveOne(outerCorner(Shape.OUTER_CORNER, 3));
        assertEquals(new IntPos(0, 0, 0), strip.controllerPos());
        assertEquals(9, strip.width());
        assertEquals(3, strip.height());
        assertFalse(strip.isFlat());

        ScreenPlacement placement = strip.placement();
        assertContinuous(placement);
        assertEquals(10, placement.length(), 1e-9); // Both faces of the corner block show the page
        assertVector(0, 0, 1, placement.facets().getFirst().origin());
        assertVector(0, 0, 1, placement.facets().getFirst().normal());
        assertVector(5, 0, -4, placement.facets().getLast().opposite());
        assertVector(1, 0, 0, placement.facets().getLast().normal());
    }

    @Test
    void roundOuterCornerIsAQuarterCircle() {
        SolvedStrip strip = solveOne(outerCorner(Shape.OUTER_CURVE, 2));
        ScreenPlacement placement = strip.placement();
        assertContinuous(placement);
        assertEquals(8 + QUARTER_CIRCLE, placement.length(), 1e-9);
        assertEquals(Math.PI / 2, QUARTER_CIRCLE, 0.01);
        assertEquals(8 + PanelProfile.CURVE_SEGMENTS, placement.facets().size());

        for (Facet facet : placement.facets().subList(4, 4 + PanelProfile.CURVE_SEGMENTS)) {
            Vector axis = new Vector(4, 0, 0);
            assertEquals(1, facet.origin().minus(axis).length(), 1e-9);
            assertTrue(facet.origin().minus(axis).dot(facet.normal()) > 0, "Must face away from the axis");
        }
    }

    @Test
    void innerCornerJoinsTwoWallsOfARoom() {
        // Wall facing south along z = 0, corner block, and a wall facing west in front of it
        Map<IntPos, PanelProfile> panels = new HashMap<>();
        for (int y = 0; y < 2; y++) {
            for (int i = 0; i < 3; i++) {
                panels.put(new IntPos(i, y, 0), SOUTH);
                panels.put(new IntPos(3, y, 1 + i), WEST);
            }
            panels.put(new IntPos(3, y, 0), new PanelProfile(Shape.INNER_CORNER, FaceBasis.WEST));
        }
        SolvedStrip strip = solveOne(panels);
        assertEquals(7, strip.width());

        ScreenPlacement placement = strip.placement();
        assertContinuous(placement);
        assertEquals(6, placement.length(), 1e-9); // The corner block itself is hidden behind the walls
        assertEquals(6, placement.facets().size());
        assertVector(3, 0, 1, placement.facets().get(3).origin());
        assertVector(-1, 0, 0, placement.facets().get(3).normal());
    }

    @Test
    void innerCurveIsHollowedOut() {
        // Two walls that are one block farther back on both sides of the curved panel
        Map<IntPos, PanelProfile> panels = Map.of(
                new IntPos(0, 5, 0), SOUTH,
                new IntPos(1, 5, 1), new PanelProfile(Shape.INNER_CURVE, FaceBasis.WEST),
                new IntPos(2, 5, 2), WEST
        );
        ScreenPlacement placement = solveOne(panels).placement();
        assertContinuous(placement);
        assertEquals(2 + QUARTER_CIRCLE, placement.length(), 1e-9);
        for (Facet facet : placement.facets().subList(1, 1 + PanelProfile.CURVE_SEGMENTS)) {
            Vector axis = new Vector(1, 5, 2);
            assertEquals(1, facet.origin().minus(axis).length(), 1e-9);
            assertTrue(facet.origin().minus(axis).dot(facet.normal()) < 0, "Must face the axis");
        }
    }

    @Test
    void rowOfSlantedPanelsFormsAWideCurve() {
        Map<IntPos, PanelProfile> panels = new HashMap<>();
        panels.put(new IntPos(0, 0, 0), SOUTH);
        for (int i = 1; i <= 3; i++) {
            panels.put(new IntPos(i, 0, i), new PanelProfile(Shape.SLANT, FaceBasis.WEST));
        }
        panels.put(new IntPos(4, 0, 4), WEST);
        ScreenPlacement placement = solveOne(panels).placement();
        assertContinuous(placement);
        assertEquals(2 + 3 * Math.sqrt(2), placement.length(), 1e-9);
        assertVector(-Math.sqrt(0.5), 0, Math.sqrt(0.5), placement.facets().get(2).normal());
    }

    @Test
    void everyShapeIsContinuousInEveryDirection() {
        for (Shape shape : Shape.values()) {
            for (FaceBasis facing : PanelProfile.facings()) {
                PanelProfile profile = new PanelProfile(shape, facing);
                assertEquals(profile, PanelProfile.fromCode(profile.code()));
                assertContinuous(ScreenPlacement.of(new IntPos(-3, 70, 9), List.of(profile), 2));
                for (PanelProfile.Point point : profile.path()) {
                    assertTrue(point.u() >= 0 && point.u() <= 1 && point.w() >= 0 && point.w() <= 1);
                }
            }
        }
        assertNull(PanelProfile.fromCode(-1));
        assertNull(PanelProfile.fromCode(Shape.values().length * 4));
        assertThrows(IllegalArgumentException.class, () -> PanelProfile.flat(FaceBasis.UP));
    }

    @Test
    void flatWallsNeverJoinAroundACornerByThemselves() {
        // The surfaces touch at x = 3, z = 1, but worlds made before curved panels existed must not change
        Map<IntPos, PanelProfile> panels = Map.of(new IntPos(2, 0, 0), SOUTH, new IntPos(3, 0, 1), WEST);
        assertEquals(2, solve(panels).size());
        assertTrue(solve(panels).stream().allMatch(SolvedStrip::isFlat));
    }

    @Test
    void pillarGoesAllTheWayAroundAndStartsAtTheSeam() {
        // Two by two blocks: every panel is a quarter of the circle around x = 1, z = 1
        Map<IntPos, PanelProfile> panels = Map.of(
                new IntPos(0, 0, 0), new PanelProfile(Shape.OUTER_CURVE, FaceBasis.NORTH),
                new IntPos(0, 0, 1), new PanelProfile(Shape.OUTER_CURVE, FaceBasis.WEST),
                new IntPos(1, 0, 1), new PanelProfile(Shape.OUTER_CURVE, FaceBasis.SOUTH),
                new IntPos(1, 0, 0), new PanelProfile(Shape.OUTER_CURVE, FaceBasis.EAST)
        );
        for (IntPos seam : panels.keySet()) {
            List<SolvedStrip> strips = CurvedMultiblockSolver.solve(panels, 24, 16, seam);
            assertEquals(1, strips.size());
            assertEquals(seam, strips.getFirst().controllerPos());
            ScreenPlacement placement = strips.getFirst().placement();
            assertContinuous(placement);
            assertTrue(placement.closed());
            assertEquals(4 * QUARTER_CIRCLE, placement.length(), 1e-9);
            Facet first = placement.facets().getFirst();
            Facet last = placement.facets().getLast();
            assertEquals(0, first.point(0, 0, 0.1).minus(last.point(last.end(), 0, 0.1)).length(), 1e-9);
        }
        assertFalse(solveOne(outerCorner(Shape.OUTER_CURVE, 1)).placement().closed());
    }

    @Test
    void respectsTheSizeLimitsOfTheServer() {
        Map<IntPos, PanelProfile> panels = outerCorner(Shape.OUTER_CURVE, 5);
        List<SolvedStrip> strips = CurvedMultiblockSolver.solve(panels, 4, 3, null);
        Set<IntPos> covered = new HashSet<>();
        for (SolvedStrip strip : strips) {
            assertTrue(strip.width() <= 4 && strip.height() <= 3, strip.toString());
            assertEquals(strip.width() * strip.height(), strip.members().size());
            assertEquals(strip.controllerPos(), strip.members().getFirst());
            strip.members().forEach(member -> assertTrue(covered.add(member), "Panel in two screens: " + member));
            assertContinuous(strip.placement());
        }
        assertEquals(panels.keySet(), covered);
    }

    @Test
    void removingTheCornerLeavesTwoFlatScreens() {
        Map<IntPos, PanelProfile> panels = outerCorner(Shape.OUTER_CURVE, 2);
        panels.keySet().removeIf(pos -> pos.x() == 4 && pos.z() == 0);
        List<SolvedStrip> strips = solve(panels);
        assertEquals(2, strips.size());
        assertTrue(strips.stream().allMatch(strip -> strip.isFlat() && strip.width() == 4 && strip.height() == 2));
    }

    @Test
    void unfinishedColumnDoesNotTearTheWallApart() {
        Map<IntPos, PanelProfile> panels = outerCorner(Shape.OUTER_CURVE, 3);
        panels.remove(new IntPos(4, 2, 0));
        List<SolvedStrip> strips = solve(panels);
        assertTrue(strips.stream().anyMatch(strip -> strip.width() == 9 && strip.height() == 2), strips.toString());
        assertEquals(panels.size(), strips.stream().mapToInt(strip -> strip.members().size()).sum());
    }

    @Test
    void curveInFrontOfAWallTakesOverOnceItIsAsHighAsTheWall() {
        Map<IntPos, PanelProfile> panels = new HashMap<>();
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 4; x++) {
                panels.put(new IntPos(x, y, 0), SOUTH);
            }
        }
        PanelProfile curve = new PanelProfile(Shape.INNER_CURVE, FaceBasis.WEST);
        panels.put(new IntPos(3, 0, 1), curve);
        assertTrue(solve(panels).stream().anyMatch(strip -> strip.isFlat() && strip.width() == 4 && strip.height() == 3));

        panels.put(new IntPos(3, 1, 1), curve);
        panels.put(new IntPos(3, 2, 1), curve);
        assertTrue(solve(panels).stream().anyMatch(strip -> !strip.isFlat() && strip.width() == 4 && strip.height() == 3));
    }

    @Test
    void positionsFollowFromTheFirstColumn() {
        for (SolvedStrip strip : solve(outerCorner(Shape.OUTER_CURVE, 2))) {
            assertEquals(strip.members().subList(0, strip.width()),
                    CurvedMultiblockSolver.cells(strip.controllerPos(), strip.columns()));
        }
    }
}

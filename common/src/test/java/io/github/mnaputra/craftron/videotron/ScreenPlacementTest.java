package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Notch;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Vector;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenPlacementTest {
    /** 6x4 south-facing wall spanning x 0..6, y 0..4 on the plane z = 1. */
    private static final ScreenPlacement SOUTH = ScreenPlacement.of(new IntPos(0, 0, 0), FaceBasis.SOUTH, 6, 4);

    /** 2 panels facing south on z = 1, a sharp corner around x = 3, and 2 panels facing east; 3 blocks high. */
    private static final ScreenPlacement CORNER = ScreenPlacement.of(new IntPos(0, 0, 0), List.of(
            PanelProfile.flat(FaceBasis.SOUTH),
            PanelProfile.flat(FaceBasis.SOUTH),
            new PanelProfile(Shape.OUTER_CORNER, FaceBasis.SOUTH),
            PanelProfile.flat(FaceBasis.EAST),
            PanelProfile.flat(FaceBasis.EAST)
    ), 3);

    /** Half a circle around x = 1, z = 0, open to the south. */
    private static final ScreenPlacement ALCOVE = ScreenPlacement.of(new IntPos(0, 0, -1), List.of(
            new PanelProfile(Shape.INNER_CURVE, FaceBasis.SOUTH),
            new PanelProfile(Shape.INNER_CURVE, FaceBasis.WEST)
    ), 2);

    @Test
    void centerLiesOnTheGlowingFaceForWallsAndFloors() {
        assertEquals(3.0, SOUTH.centerX(), 1e-9);
        assertEquals(2.0, SOUTH.centerY(), 1e-9);
        assertEquals(1.0, SOUTH.centerZ(), 1e-9);

        // 3x2 north wall over x {0,1,2}: controller is the viewer's bottom-left, i.e. the highest x
        ScreenPlacement north = ScreenPlacement.of(new IntPos(2, 0, 5), FaceBasis.NORTH, 3, 2);
        assertEquals(1.5, north.centerX(), 1e-9);
        assertEquals(5.0, north.centerZ(), 1e-9);

        // 4x2 floor over z {0,1}: controller is at the highest z
        ScreenPlacement floor = ScreenPlacement.of(new IntPos(0, 64, 1), FaceBasis.UP, 4, 2);
        assertEquals(2.0, floor.centerX(), 1e-9);
        assertEquals(65.0, floor.centerY(), 1e-9);
        assertEquals(1.0, floor.centerZ(), 1e-9);
    }

    @Test
    void distanceUsesNearestPointOfTheScreen() {
        assertEquals(5.0, SOUTH.distanceTo(0.5, 1.0, 6.0), 1e-9);
        assertEquals(5.0, SOUTH.distanceTo(9.0, 2.0, 5.0), 1e-9); // 3 past the edge, 4 in front
        assertEquals(0.0, SOUTH.distanceTo(3.0, 2.0, 1.0), 1e-9);
    }

    @Test
    void behindOnlyWhenEveryCornerIsBehindTheCamera() {
        assertFalse(SOUTH.isEntirelyBehind(3, 2, 6, 0, 0, -1));
        assertTrue(SOUTH.isEntirelyBehind(3, 2, 6, 0, 0, 1));
        // Looking along +X from the middle: half of the wall is still in front of the camera
        assertFalse(SOUTH.isEntirelyBehind(3, 2, 6, 1, 0, 0));
        assertTrue(SOUTH.isEntirelyBehind(7, 2, 6, 1, 0, 0));
    }

    @Test
    void centerOfABentScreenIsTheMiddleOfItsSurface() {
        assertEquals(6, CORNER.length(), 1e-9);
        assertEquals((1.5 * 3 + 3.0 * 3) / 6, CORNER.centerX(), 1e-9);
        assertEquals(1.5, CORNER.centerY(), 1e-9);
        assertEquals((1.0 * 3 - 0.5 * 3) / 6, CORNER.centerZ(), 1e-9);
    }

    @Test
    void distanceFollowsTheSurfaceAroundTheCorner() {
        assertEquals(2.0, CORNER.distanceTo(1, 1, 3), 1e-9);
        assertEquals(2.0, CORNER.distanceTo(5, 1, -1), 1e-9);
        assertEquals(Math.sqrt(8), CORNER.distanceTo(5, 1, 3), 1e-9);
        assertEquals(5.0, CORNER.distanceTo(1, 7, 4), 1e-9); // 4 above the top, 3 in front

        assertEquals(1.0, ALCOVE.distanceTo(1, 1, 0), 0.01); // Same distance to every point of the curve
        assertEquals(0.5, ALCOVE.distanceTo(1, 1, -0.5), 0.01);
    }

    @Test
    void bentScreenIsBehindOnlyWithAllOfItsPieces() {
        // Looking away from the south side, but the east side reaches into view
        assertFalse(CORNER.isEntirelyBehind(3.5, 1, -1, 0, 0, -1));
        assertTrue(CORNER.isEntirelyBehind(3.5, 1, -2.5, 0, 0, -1));
        assertFalse(CORNER.isEntirelyBehind(1, 1, 5, 0, 0, -1));
        assertTrue(CORNER.isEntirelyBehind(1, 1, 5, 0, 0, 1));
    }

    @Test
    void hiddenInnerCornerAloneStillHasASurface() {
        ScreenPlacement alone = ScreenPlacement.of(
                new IntPos(0, 0, 0), List.of(new PanelProfile(Shape.INNER_CORNER, FaceBasis.SOUTH)), 1);
        assertEquals(1, alone.length(), 1e-9);
        assertEquals(2, alone.distanceTo(0.5, 0.5, 3), 1e-9);
    }

    @Test
    void closesTheCasingBehindADiagonalRow() {
        // Seen from the south-east; the blocks at (0, 0) and (1, -1) only touch along the edge at x = 1, z = 0
        ScreenPlacement row = ScreenPlacement.of(new IntPos(0, 5, 0),
                List.of(new PanelProfile(Shape.SLANT, FaceBasis.SOUTH), new PanelProfile(Shape.SLANT, FaceBasis.SOUTH)), 3);
        assertEquals(1, row.notches().size());
        Notch notch = row.notches().getFirst();
        assertEquals(new Vector(1, 5, 0), notch.edge());
        assertEquals(new IntPos(0, 5, -1), notch.cell());
        // From one back corner to the other, seen from the north-west
        assertEquals(new Vector(1, 5, -1), notch.left());
        assertEquals(new Vector(0, 5, 0), notch.right());
        assertTrue(notch.normal().dot(row.facets().getFirst().normal()) < -0.999);
    }

    @Test
    void closesTheCasingOnBothSidesOfAHollowCurve() {
        List<PanelProfile> columns = List.of(PanelProfile.flat(FaceBasis.SOUTH),
                new PanelProfile(Shape.INNER_CURVE, FaceBasis.WEST), PanelProfile.flat(FaceBasis.WEST));
        ScreenPlacement hollow = ScreenPlacement.of(new IntPos(0, 0, 0), columns, 2);
        assertEquals(List.of(new IntPos(1, 0, 0), new IntPos(2, 0, 1)), hollow.notches().stream().map(Notch::cell).toList());
        // Both gaps end at the back corner of the curved panel and lie in one plane
        assertEquals(hollow.notches().get(0).left(), hollow.notches().get(1).right());
        assertEquals(hollow.notches().get(0).normal(), hollow.notches().get(1).normal());
    }

    @Test
    void panelsSideBySideHaveNoGap() {
        ScreenPlacement corner = ScreenPlacement.of(new IntPos(0, 0, 0), List.of(PanelProfile.flat(FaceBasis.SOUTH),
                new PanelProfile(Shape.OUTER_CURVE, FaceBasis.SOUTH), PanelProfile.flat(FaceBasis.EAST)), 1);
        assertTrue(corner.notches().isEmpty());
        assertTrue(ScreenPlacement.of(new IntPos(0, 0, 0), FaceBasis.UP, 4, 4).notches().isEmpty());
    }
}

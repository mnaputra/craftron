package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenPlacementTest {
    /** 6x4 south-facing wall spanning x 0..6, y 0..4 on the plane z = 1. */
    private static final ScreenPlacement SOUTH = ScreenPlacement.of(new IntPos(0, 0, 0), FaceBasis.SOUTH, 6, 4);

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
}

package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.VideotronRaycast.HitUV;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VideotronRaycastTest {

    @Test
    void projectsCenterAndCornersOnSouthWall() {
        IntPos ctrl = new IntPos(0, 0, 0);
        HitUV center = VideotronRaycast.projectHit(ctrl, FaceBasis.SOUTH, 3, 2, 1.5, 1.0, 1.0, 1280, 720);
        assertEquals(0.5, center.u(), 1e-6);
        assertEquals(0.5, center.v(), 1e-6);
        assertEquals(640, center.pixelX());
        assertEquals(360, center.pixelY());

        HitUV topLeft = VideotronRaycast.projectHit(ctrl, FaceBasis.SOUTH, 3, 2, 0.0, 2.0, 1.0, 1280, 720);
        assertEquals(0.0, topLeft.u(), 1e-6);
        assertEquals(0.0, topLeft.v(), 1e-6);
        assertEquals(0, topLeft.pixelX());
        assertEquals(0, topLeft.pixelY());

        HitUV bottomRight = VideotronRaycast.projectHit(ctrl, FaceBasis.SOUTH, 3, 2, 3.0, 0.0, 1.0, 1280, 720);
        assertEquals(1.0, bottomRight.u(), 1e-6);
        assertEquals(1.0, bottomRight.v(), 1e-6);
        assertEquals(1279, bottomRight.pixelX());
        assertEquals(719, bottomRight.pixelY());
    }

    @Test
    void projectsCornersOnNorthWallWithoutMirroring() {
        // 3x2 North wall at x in {0,1,2}, y in {0,1}, z=5 -> controller at (2, 0, 5)
        IntPos ctrl = new IntPos(2, 0, 5);
        // Viewer looking South at North face sees x=3 as left edge, x=0 as right edge
        HitUV topLeft = VideotronRaycast.projectHit(ctrl, FaceBasis.NORTH, 3, 2, 3.0, 2.0, 5.0, 1920, 1080);
        assertEquals(0.0, topLeft.u(), 1e-6);
        assertEquals(0.0, topLeft.v(), 1e-6);

        HitUV bottomRight = VideotronRaycast.projectHit(ctrl, FaceBasis.NORTH, 3, 2, 0.0, 0.0, 5.0, 1920, 1080);
        assertEquals(1.0, bottomRight.u(), 1e-6);
        assertEquals(1.0, bottomRight.v(), 1e-6);
    }

    @Test
    void projectsFloorFacingUp() {
        IntPos ctrl = new IntPos(0, 64, 1);
        HitUV center = VideotronRaycast.projectHit(ctrl, FaceBasis.UP, 4, 2, 2.0, 65.0, 1.0, 1280, 720);
        assertEquals(0.5, center.u(), 1e-6);
        assertEquals(0.5, center.v(), 1e-6);
    }
}

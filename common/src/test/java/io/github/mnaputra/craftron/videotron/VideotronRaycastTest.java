package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Facet;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Vector;
import io.github.mnaputra.craftron.videotron.VideotronRaycast.HitUV;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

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

    private static ScreenPlacement corner(Shape shape) {
        return ScreenPlacement.of(new IntPos(0, 0, 0), List.of(
                PanelProfile.flat(FaceBasis.SOUTH),
                new PanelProfile(shape, FaceBasis.SOUTH),
                PanelProfile.flat(FaceBasis.EAST)
        ), 2);
    }

    @Test
    void lineOfSightAgreesWithTheProjectionOnFlatScreens() {
        ScreenPlacement flat = ScreenPlacement.of(new IntPos(2, 0, 5), FaceBasis.NORTH, 3, 2);
        HitUV expected = VideotronRaycast.projectHit(
                new IntPos(2, 0, 5), FaceBasis.NORTH, 3, 2, 0.7, 1.2, 5.0, 1280, 720);
        HitUV actual = VideotronRaycast.intersect(flat, 2, 1.6, 1, 0.7, 1.2, 5.0, 1280, 720);
        assertEquals(expected.u(), actual.u(), 1e-9);
        assertEquals(expected.v(), actual.v(), 1e-9);
        assertEquals(expected.pixelX(), actual.pixelX());
        assertEquals(expected.pixelY(), actual.pixelY());
    }

    @Test
    void hitsBothSidesOfASharpCorner() {
        ScreenPlacement corner = corner(Shape.OUTER_CORNER);
        // 4 blocks long: south wall, both faces of the corner, east wall
        assertEquals(0.125, VideotronRaycast.intersect(corner, 0.5, 1, 4, 0.5, 1, 1, 1280, 720).u(), 1e-9);
        assertEquals(0.375, VideotronRaycast.intersect(corner, 1.5, 1, 4, 1.5, 1, 1, 1280, 720).u(), 1e-9);
        assertEquals(0.625, VideotronRaycast.intersect(corner, 5, 1, 0.5, 2, 1, 0.5, 1280, 720).u(), 1e-9);
        HitUV end = VideotronRaycast.intersect(corner, 5, 2, -1, 2, 2, -1, 1280, 720);
        assertEquals(1279, end.pixelX());
        assertEquals(0, end.pixelY());
    }

    @Test
    void findsEveryPieceOfACurveBehindItsBoxyOutline() {
        for (Shape shape : List.of(Shape.OUTER_CURVE, Shape.SLANT, Shape.INNER_CURVE)) {
            ScreenPlacement screen = ScreenPlacement.of(
                    new IntPos(-4, 60, 7), List.of(new PanelProfile(shape, FaceBasis.EAST)), 1);
            for (Facet facet : screen.facets()) {
                double s = facet.start() + facet.width() * 0.3;
                Vector target = facet.point(s, 0.25, 0);
                Vector eye = target.plus(facet.normal().times(0.6)).plus(facet.right().times(0.1));
                // The outline is hit up to a few pixels in front of the surface
                Vector hit = target.plus(eye.minus(target).times(0.2));
                HitUV uv = VideotronRaycast.intersect(
                        screen, eye.x(), eye.y(), eye.z(), hit.x(), hit.y(), hit.z(), 1920, 1080);
                assertNotNull(uv, shape + " " + facet);
                assertEquals(s / screen.length(), uv.u(), 1e-9);
                assertEquals(0.75, uv.v(), 1e-9);
            }
        }
    }

    @Test
    void looksOverTheCasingIntoAHollowButNotThroughIt() {
        // Quarter circle around x = 0, z = 1 in the block at the origin; its casing fills the corner at x = 1, z = 0
        ScreenPlacement hollow = ScreenPlacement.of(
                new IntPos(0, 0, 0), List.of(new PanelProfile(Shape.INNER_CURVE, FaceBasis.WEST)), 1);
        // Enters the open part through the top, more than a block away from where it meets the surface
        HitUV over = VideotronRaycast.intersect(hollow, -0.147, 1.24, 1.147, 0.05, 1, 0.95, 1280, 720);
        assertNotNull(over);
        assertEquals(0.5, over.u(), 0.01);
        assertEquals(0.8, over.v(), 0.01);
        // Enters the casing first and would come out through the surface from behind
        assertNull(VideotronRaycast.intersect(hollow, 1.2, 1.3, -0.2, 0.95, 1, 0.05, 1280, 720));
    }

    @Test
    void ignoresTheBackAndWhateverLiesFarBehindTheOutline() {
        ScreenPlacement corner = corner(Shape.OUTER_CURVE);
        assertNull(VideotronRaycast.intersect(corner, 0.5, 1, -3, 0.5, 1, 0, 1280, 720));
        assertNull(VideotronRaycast.intersect(corner, 0.5, 5, 0.5, 0.5, 2, 0.5, 1280, 720));
        // Something else stands two blocks in front of the screen
        assertNull(VideotronRaycast.intersect(corner, 0.5, 1, 4, 0.5, 1, 3, 1280, 720));
        // Past the edge of the screen
        assertNull(VideotronRaycast.intersect(corner, -0.5, 1, 4, -0.5, 1, 1, 1280, 720));
    }
}

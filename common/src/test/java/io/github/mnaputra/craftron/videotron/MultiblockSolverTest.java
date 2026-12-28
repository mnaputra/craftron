package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiblockSolverTest {

    @Test
    void everyFaceBasisIsRightHanded() {
        for (FaceBasis b : FaceBasis.values()) {
            // right x up MUST equal normal
            int cx = b.ry * b.uz - b.rz * b.uy;
            int cy = b.rz * b.ux - b.rx * b.uz;
            int cz = b.rx * b.uy - b.ry * b.ux;
            assertEquals(b.nx, cx, "normal.x mismatch for " + b);
            assertEquals(b.ny, cy, "normal.y mismatch for " + b);
            assertEquals(b.nz, cz, "normal.z mismatch for " + b);
        }
    }

    @Test
    void mergesSimple3x2WallOnNorthFace() {
        Set<IntPos> panels = new HashSet<>();
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 2; y++) {
                panels.add(new IntPos(x, y, 5));
            }
        }
        SolvedScreen screen = MultiblockSolver.solveRectangleContaining(new IntPos(1, 1, 5), FaceBasis.NORTH, panels);
        assertEquals(3, screen.width());
        assertEquals(2, screen.height());
        assertEquals(6, screen.members().size());
        // For NORTH, right=(-1,0,0) so minU is highest X (x=2), minV is lowest Y (y=0)
        assertEquals(new IntPos(2, 0, 5), screen.controllerPos());
    }

    @Test
    void mergesFloorAndCeilingPanels() {
        Set<IntPos> floor = new HashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                floor.add(new IntPos(x, 64, z));
            }
        }
        SolvedScreen upScreen = MultiblockSolver.solveRectangleContaining(new IntPos(2, 64, 0), FaceBasis.UP, floor);
        assertEquals(4, upScreen.width());
        assertEquals(2, upScreen.height());
        assertEquals(8, upScreen.members().size());

        SolvedScreen downScreen = MultiblockSolver.solveRectangleContaining(new IntPos(2, 64, 0), FaceBasis.DOWN, floor);
        assertEquals(4, downScreen.width());
        assertEquals(2, downScreen.height());
    }

    @Test
    void splitsCleanlyWhenCenterPanelRemoved() {
        Set<IntPos> panels = new HashSet<>();
        // 3x1 horizontal bar with middle removed -> two 1x1 screens
        panels.add(new IntPos(0, 10, 0));
        panels.add(new IntPos(2, 10, 0));
        List<SolvedScreen> screens = MultiblockSolver.partitionScreens(FaceBasis.SOUTH, panels);
        assertEquals(2, screens.size());
        assertTrue(screens.stream().allMatch(s -> s.width() == 1 && s.height() == 1));
    }

    @Test
    void extractsLargestValidRectangleFromLShape() {
        Set<IntPos> lShape = new HashSet<>();
        // 2x2 block + 1 protruding wing
        lShape.add(new IntPos(0, 0, 0));
        lShape.add(new IntPos(1, 0, 0));
        lShape.add(new IntPos(0, 1, 0));
        lShape.add(new IntPos(1, 1, 0));
        lShape.add(new IntPos(2, 0, 0));

        SolvedScreen mainRect = MultiblockSolver.solveRectangleContaining(new IntPos(0, 1, 0), FaceBasis.SOUTH, lShape);
        assertEquals(2, mainRect.width());
        assertEquals(2, mainRect.height());
        assertEquals(4, mainRect.members().size());
    }

    @Test
    void splitsWallsLargerThanTheServerAllows() {
        Set<IntPos> wall = new HashSet<>();
        for (int x = 0; x < 10; x++) {
            for (int y = 0; y < 6; y++) {
                wall.add(new IntPos(x, y, 0));
            }
        }
        assertEquals(1, MultiblockSolver.partitionScreens(FaceBasis.SOUTH, wall).size());

        List<SolvedScreen> screens = MultiblockSolver.partitionScreens(FaceBasis.SOUTH, wall, 4, 3);
        Set<IntPos> covered = new HashSet<>();
        for (SolvedScreen screen : screens) {
            assertTrue(screen.width() <= 4 && screen.height() <= 3, screen.toString());
            screen.members().forEach(member -> assertTrue(covered.add(member), "Panel in two screens: " + member));
        }
        assertEquals(wall, covered);
    }
}

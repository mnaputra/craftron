package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CurvedPanelFitterTest {
    private static final PanelProfile SOUTH = PanelProfile.flat(FaceBasis.SOUTH);
    private static final PanelProfile EAST = PanelProfile.flat(FaceBasis.EAST);
    private static final PanelProfile WEST = PanelProfile.flat(FaceBasis.WEST);

    private static final class World implements CurvedPanelFitter.Surroundings {
        private final Map<IntPos, PanelProfile> panels = new HashMap<>();
        private final Set<IntPos> stone = new HashSet<>();

        @Override
        public PanelProfile panelAt(IntPos pos) {
            return panels.get(pos);
        }

        @Override
        public boolean isOpen(IntPos pos) {
            return !stone.contains(pos) && !panels.containsKey(pos);
        }

        private World with(int x, int y, int z, PanelProfile profile) {
            panels.put(new IntPos(x, y, z), profile);
            return this;
        }

        private PanelProfile place(int x, int y, int z, FaceBasis viewer, boolean sharp) {
            PanelProfile placed = CurvedPanelFitter.place(this, new IntPos(x, y, z), viewer, sharp);
            with(x, y, z, placed);
            return placed;
        }

        private PanelProfile refit(int x, int y, int z) {
            IntPos pos = new IntPos(x, y, z);
            with(x, y, z, CurvedPanelFitter.refit(this, pos, panels.get(pos)));
            return panels.get(pos);
        }
    }

    private static PanelProfile profile(Shape shape, FaceBasis facing) {
        return new PanelProfile(shape, facing);
    }

    @Test
    void lonePanelBulgesTowardsThePlayer() {
        assertEquals(profile(Shape.OUTER_CURVE, FaceBasis.EAST), new World().place(0, 0, 0, FaceBasis.EAST, false));
        assertEquals(profile(Shape.OUTER_CORNER, FaceBasis.EAST), new World().place(0, 0, 0, FaceBasis.EAST, true));
    }

    @Test
    void continuesAWallAroundABuildingWhereverThePlayerStands() {
        for (FaceBasis viewer : PanelProfile.facings()) {
            World world = new World().with(0, 0, 0, SOUTH);
            assertEquals(profile(Shape.OUTER_CURVE, FaceBasis.SOUTH), world.place(1, 0, 0, viewer, false));
            world.with(1, 0, -1, EAST);
            assertEquals(profile(Shape.OUTER_CURVE, FaceBasis.SOUTH), world.refit(1, 0, 0));
        }
        World sharp = new World().with(0, 0, 0, SOUTH);
        assertEquals(profile(Shape.OUTER_CORNER, FaceBasis.SOUTH), sharp.place(1, 0, 0, FaceBasis.SOUTH, true));
        sharp.with(1, 0, -1, EAST);
        assertEquals(profile(Shape.OUTER_CORNER, FaceBasis.SOUTH), sharp.refit(1, 0, 0));
    }

    @Test
    void becomesAnInnerCornerInARoom() {
        // The room's other wall stands right beside the new panel
        World room = new World().with(0, 0, 0, SOUTH);
        room.stone.add(new IntPos(2, 0, 0));
        assertEquals(profile(Shape.INNER_CORNER, FaceBasis.WEST), room.place(1, 0, 0, FaceBasis.WEST, false));

        // Without it, the second wall decides
        World open = new World().with(0, 0, 0, SOUTH);
        assertEquals(Shape.OUTER_CURVE, open.place(1, 0, 0, FaceBasis.WEST, false).shape());
        open.with(1, 0, 1, WEST);
        assertEquals(profile(Shape.INNER_CORNER, FaceBasis.WEST), open.refit(1, 0, 0));

        // It stays while one wall remains, but shows something again once it is alone
        open.panels.remove(new IntPos(1, 0, 1));
        assertEquals(profile(Shape.INNER_CORNER, FaceBasis.WEST), open.refit(1, 0, 0));
        open.panels.remove(new IntPos(0, 0, 0));
        assertEquals(profile(Shape.OUTER_CURVE, FaceBasis.WEST), open.refit(1, 0, 0));
    }

    @Test
    void roundsAnInnerCornerDiagonallyInFrontOfTheWalls() {
        World world = new World().with(0, 0, 0, SOUTH);
        assertEquals(profile(Shape.INNER_CURVE, FaceBasis.WEST), world.place(1, 0, 1, FaceBasis.WEST, false));
        world.with(2, 0, 2, WEST);
        assertEquals(profile(Shape.INNER_CURVE, FaceBasis.WEST), world.refit(1, 0, 1));
    }

    @Test
    void diagonalRowStraightensIntoAWideCurve() {
        World world = new World().with(0, 0, 0, SOUTH);
        world.place(1, 0, 1, FaceBasis.WEST, false);
        assertEquals(profile(Shape.SLANT, FaceBasis.WEST), world.place(2, 0, 2, FaceBasis.WEST, false));
        assertEquals(profile(Shape.SLANT, FaceBasis.WEST), world.refit(1, 0, 1));
        world.with(3, 0, 3, WEST);
        assertEquals(profile(Shape.SLANT, FaceBasis.WEST), world.refit(2, 0, 2));
    }

    @Test
    void stepBetweenTwoWallsIsStraight() {
        World world = new World().with(0, 0, 0, SOUTH).with(2, 0, -1, SOUTH);
        assertEquals(profile(Shape.SLANT, FaceBasis.SOUTH), world.place(1, 0, 0, FaceBasis.SOUTH, false));
    }

    @Test
    void columnsStayAlike() {
        World world = new World().with(0, 0, 0, SOUTH);
        PanelProfile bottom = world.place(1, 0, 1, FaceBasis.WEST, false);
        assertEquals(bottom, world.place(1, 1, 1, FaceBasis.EAST, true));
        assertEquals(bottom, world.place(1, 2, 1, FaceBasis.SOUTH, false));

        World sharp = new World();
        sharp.place(0, 5, 0, FaceBasis.NORTH, true);
        assertEquals(profile(Shape.OUTER_CORNER, FaceBasis.NORTH), sharp.place(0, 4, 0, FaceBasis.EAST, false));
    }

    @Test
    void pillarIsRound() {
        World world = new World();
        world.place(0, 0, 0, FaceBasis.NORTH, false);
        world.place(0, 0, 1, FaceBasis.WEST, false);
        world.place(1, 0, 1, FaceBasis.SOUTH, false);
        world.place(1, 0, 0, FaceBasis.EAST, false);
        for (IntPos pos : Set.copyOf(world.panels.keySet())) {
            assertEquals(Shape.OUTER_CURVE, world.refit(pos.x(), pos.y(), pos.z()).shape(), pos.toString());
        }
        assertEquals(1, CurvedMultiblockSolver.solve(world.panels, 24, 16, null).size());
    }

    @Test
    void refittingSettlesWhereverPanelsArePlaced() {
        // Every arrangement of up to 3 kinds of panels around a curved one must reach a stable shape
        PanelProfile[] kinds = {null, SOUTH, EAST, WEST, PanelProfile.flat(FaceBasis.NORTH),
                profile(Shape.SLANT, FaceBasis.SOUTH), profile(Shape.OUTER_CURVE, FaceBasis.WEST)};
        for (int code = 0; code < 7 * 7 * 7 * 7; code++) {
            World world = new World();
            int rest = code;
            for (int[] offset : new int[][] {{-1, 0}, {0, 1}, {1, -1}, {1, 1}}) {
                PanelProfile kind = kinds[rest % 7];
                rest /= 7;
                if (kind != null) {
                    world.with(offset[0], 0, offset[1], kind);
                }
            }
            PanelProfile placed = world.place(0, 0, 0, FaceBasis.SOUTH, false);
            PanelProfile first = world.refit(0, 0, 0);
            assertEquals(first, world.refit(0, 0, 0), "Placed " + placed + " among " + world.panels);
        }
    }
}

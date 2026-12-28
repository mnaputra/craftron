package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.videotron.MultiblockSolver;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Rebuilds coplanar multiblock Videotron structures in a Minecraft {@link Level}
 * whenever an {@link LedPanelBlock} is placed or removed.
 */
public final class LedPanelMultiblockManager {
    private static final int MAX_SCAN_PANELS = MultiblockSolver.MAX_WIDTH * MultiblockSolver.MAX_HEIGHT * 2;

    private LedPanelMultiblockManager() {}

    public static FaceBasis toFaceBasis(Direction direction) {
        return switch (direction) {
            case NORTH -> FaceBasis.NORTH;
            case SOUTH -> FaceBasis.SOUTH;
            case EAST -> FaceBasis.EAST;
            case WEST -> FaceBasis.WEST;
            case UP -> FaceBasis.UP;
            case DOWN -> FaceBasis.DOWN;
        };
    }

    public static void rebuildAround(Level level, BlockPos origin, Direction facing, boolean excludeOrigin) {
        if (level.isClientSide()) {
            return;
        }
        FaceBasis basis = toFaceBasis(facing);

        Set<IntPos> found = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();

        if (!excludeOrigin && isMatchingPanel(level, origin, facing)) {
            found.add(toIntPos(origin));
            queue.add(origin);
        } else {
            for (BlockPos neighbor : inPlaneNeighbors(origin, basis)) {
                if (isMatchingPanel(level, neighbor, facing)) {
                    IntPos ip = toIntPos(neighbor);
                    if (found.add(ip)) {
                        queue.add(neighbor);
                    }
                }
            }
        }

        while (!queue.isEmpty() && found.size() < MAX_SCAN_PANELS) {
            BlockPos curr = queue.poll();
            for (BlockPos next : inPlaneNeighbors(curr, basis)) {
                if (excludeOrigin && next.equals(origin)) {
                    continue;
                }
                IntPos ip = toIntPos(next);
                if (!found.contains(ip) && isMatchingPanel(level, next, facing)) {
                    found.add(ip);
                    queue.add(next);
                }
            }
        }

        if (found.isEmpty()) {
            return;
        }

        LedPanelBlockEntity best = null;
        int bestScore = -1;
        for (IntPos ip : found) {
            if (level.getBlockEntity(toBlockPos(ip)) instanceof LedPanelBlockEntity panel && panel.isController()) {
                int area = panel.getScreenWidth() * panel.getScreenHeight();
                boolean customized = !UrlSanitizer.DEFAULT_URL.equals(panel.getUrl())
                        || panel.getRedstoneMode() != RedstoneMode.IGNORE;
                int score = area + (customized ? 1000 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    best = panel;
                }
            }
        }

        CraftronServerConfig config = CraftronServerConfig.get();
        List<SolvedScreen> screens = MultiblockSolver.partitionScreens(
                basis, found, config.maxScreenWidth(), config.maxScreenHeight());
        for (SolvedScreen screen : screens) {
            BlockPos controllerBlockPos = toBlockPos(screen.controllerPos());
            for (IntPos member : screen.members()) {
                BlockPos memberPos = toBlockPos(member);
                if (level.getBlockEntity(memberPos) instanceof LedPanelBlockEntity panel) {
                    panel.setMultiblockStructure(
                            controllerBlockPos,
                            memberPos.equals(controllerBlockPos),
                            screen.width(),
                            screen.height(),
                            best
                    );
                }
            }
        }
    }

    private static boolean isMatchingPanel(Level level, BlockPos pos, Direction facing) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof LedPanelBlock
                && state.hasProperty(LedPanelBlock.FACING)
                && state.getValue(LedPanelBlock.FACING) == facing;
    }

    private static BlockPos[] inPlaneNeighbors(BlockPos pos, FaceBasis basis) {
        return new BlockPos[]{
                pos.offset(basis.rx, basis.ry, basis.rz),
                pos.offset(-basis.rx, -basis.ry, -basis.rz),
                pos.offset(basis.ux, basis.uy, basis.uz),
                pos.offset(-basis.ux, -basis.uy, -basis.uz)
        };
    }

    private static IntPos toIntPos(BlockPos pos) {
        return new IntPos(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockPos toBlockPos(IntPos pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }
}

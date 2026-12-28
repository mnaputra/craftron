package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.MultiblockSolver;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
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

        String bestUrl = UrlSanitizer.DEFAULT_URL;
        VideotronResolution bestRes = VideotronResolution.HD_1280x720;
        VideotronBrightness bestBrightness = VideotronBrightness.VIVID;
        LedPixelStyle bestPixelStyle = LedPixelStyle.SUBTLE;
        boolean bestPowered = true;
        int bestVolumePercent = SpatialAudioCalculator.MAX_VOLUME_PERCENT;
        boolean bestMuted = false;
        int bestPrevArea = -1;

        for (IntPos ip : found) {
            BlockEntity be = level.getBlockEntity(toBlockPos(ip));
            if (be instanceof LedPanelBlockEntity panel && panel.isController()) {
                int area = panel.getScreenWidth() * panel.getScreenHeight();
                boolean hasCustomUrl = !UrlSanitizer.DEFAULT_URL.equals(panel.getUrl());
                int score = area + (hasCustomUrl ? 1000 : 0);
                if (score > bestPrevArea) {
                    bestPrevArea = score;
                    bestUrl = panel.getUrl();
                    bestRes = panel.getResolution();
                    bestBrightness = panel.getBrightness();
                    bestPixelStyle = panel.getPixelStyle();
                    bestPowered = panel.isPowered();
                    bestVolumePercent = panel.getVolumePercent();
                    bestMuted = panel.isMuted();
                }
            }
        }

        List<SolvedScreen> screens = MultiblockSolver.partitionScreens(basis, found);
        for (SolvedScreen screen : screens) {
            BlockPos controllerBlockPos = toBlockPos(screen.controllerPos());
            for (IntPos member : screen.members()) {
                BlockPos memberPos = toBlockPos(member);
                BlockEntity be = level.getBlockEntity(memberPos);
                if (be instanceof LedPanelBlockEntity panel) {
                    boolean isCtrl = memberPos.equals(controllerBlockPos);
                    panel.setMultiblockStructure(
                            controllerBlockPos,
                            isCtrl,
                            screen.width(),
                            screen.height(),
                            bestUrl,
                            bestRes,
                            bestBrightness,
                            bestPixelStyle,
                            bestPowered,
                            bestVolumePercent,
                            bestMuted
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

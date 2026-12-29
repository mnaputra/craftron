package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.videotron.CurvedMultiblockSolver;
import io.github.mnaputra.craftron.videotron.CurvedMultiblockSolver.SolvedStrip;
import io.github.mnaputra.craftron.videotron.CurvedPanelFitter;
import io.github.mnaputra.craftron.videotron.CurvedPanelFitter.Surroundings;
import io.github.mnaputra.craftron.videotron.MultiblockSolver;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.SolvedScreen;
import io.github.mnaputra.craftron.videotron.PanelProfile;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rebuilds multiblock Videotron structures in a Minecraft {@link Level} whenever a panel is placed or removed.
 * Screens of {@link LedPanelBlock flat panels} alone are divided by {@link MultiblockSolver}, those with a
 * {@link CurvedLedPanelBlock curved panel} by {@link CurvedMultiblockSolver}.
 */
public final class LedPanelMultiblockManager {
    private static final int MAX_SCAN_PANELS = MultiblockSolver.MAX_WIDTH * MultiblockSolver.MAX_HEIGHT * 2;
    private static final int MAX_REFIT_CHECKS = 256;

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

    /**
     * Updates the screens around a panel that was placed, removed, or turned.
     *
     * @param before the panel until now, or {@code null} if it is new
     * @param after  the panel from now on, or {@code null} if it is gone
     */
    public static void rebuildAround(Level level, BlockPos origin, BlockState before, BlockState after) {
        if (level.isClientSide()) {
            return;
        }
        if (!rebuildCurved(level, origin, before, after)) {
            rebuildFlat(level, origin, (after != null ? after : before).getValue(LedPanelBlock.FACING), after == null);
        }
    }

    // --- Screens that go around corners and curves -------------------------------------------------------------------

    /**
     * @return {@code false} if no curved panel is involved, which leaves the flat panel to {@link #rebuildFlat}
     */
    private static boolean rebuildCurved(Level level, BlockPos origin, BlockState before, BlockState after) {
        PanelProfile oldProfile = profileOf(before);
        PanelProfile newProfile = profileOf(after);
        if (oldProfile == null && newProfile == null) {
            return false; // Floors and ceilings stay flat
        }
        Surroundings surroundings = surroundings(level);
        Set<IntPos> affected = new LinkedHashSet<>();
        if (newProfile != null) {
            affected.add(toIntPos(origin));
        }
        if (oldProfile != null) {
            affected.addAll(connected(surroundings, toIntPos(origin), oldProfile));
        }
        affected.addAll(refitCurvedPanels(level, surroundings, origin));

        Map<IntPos, PanelProfile> found = new HashMap<>();
        ArrayDeque<IntPos> queue = new ArrayDeque<>(affected);
        while (!queue.isEmpty() && found.size() < MAX_SCAN_PANELS) {
            IntPos pos = queue.poll();
            PanelProfile profile = surroundings.panelAt(pos);
            if (profile != null && found.putIfAbsent(pos, profile) == null) {
                queue.addAll(connected(surroundings, pos, profile));
            }
        }
        boolean curved = isCurved(oldProfile) || found.values().stream().anyMatch(LedPanelMultiblockManager::isCurved);
        if (!curved) {
            return false;
        }

        LedPanelBlockEntity settings = findSettings(level, found.keySet());
        IntPos seam = settings == null ? null : toIntPos(settings.getBlockPos());
        CraftronServerConfig config = CraftronServerConfig.get();
        for (SolvedStrip strip : CurvedMultiblockSolver.solve(
                found, config.maxScreenWidth(), config.maxScreenHeight(), seam)) {
            applyStructure(level, strip.controllerPos(), strip.members(), strip.width(), strip.height(),
                    strip.isFlat() ? List.of() : strip.columns(), settings);
        }
        return true;
    }

    /** Panels directly above, below, and beside a panel that belong to the same wall. */
    private static List<IntPos> connected(Surroundings surroundings, IntPos pos, PanelProfile profile) {
        List<IntPos> connected = new ArrayList<>();
        for (int dy = -1; dy <= 1; dy += 2) {
            IntPos vertical = new IntPos(pos.x(), pos.y() + dy, pos.z());
            if (profile.equals(surroundings.panelAt(vertical))) {
                connected.add(vertical);
            }
        }
        for (IntPos beside : around(pos)) {
            PanelProfile other = surroundings.panelAt(beside);
            if (other != null && (CurvedMultiblockSolver.joins(pos, profile, beside, other)
                    || CurvedMultiblockSolver.joins(beside, other, pos, profile))) {
                connected.add(beside);
            }
        }
        return connected;
    }

    /**
     * Lets the curved panels around a change adapt to it.
     *
     * @return panels whose screens change because of that
     */
    private static Set<IntPos> refitCurvedPanels(Level level, Surroundings surroundings, BlockPos origin) {
        Set<IntPos> affected = new LinkedHashSet<>();
        ArrayDeque<IntPos> queue = new ArrayDeque<>(around(toIntPos(origin)));
        queue.add(toIntPos(origin));
        for (int checks = 0; checks < MAX_REFIT_CHECKS && !queue.isEmpty(); checks++) {
            IntPos pos = queue.poll();
            PanelProfile current = surroundings.panelAt(pos);
            if (!isCurved(current)) {
                continue;
            }
            PanelProfile fitted = CurvedPanelFitter.refit(surroundings, pos, current);
            if (!fitted.equals(current)) {
                affected.addAll(connected(surroundings, pos, current));
                affected.add(pos);
                BlockPos blockPos = toBlockPos(pos);
                level.setBlock(blockPos, CurvedLedPanelBlock.withProfile(level.getBlockState(blockPos), fitted),
                        Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ON_PLACE);
                queue.addAll(around(pos));
            }
        }
        return affected;
    }

    /** The 8 positions at the same height. */
    private static List<IntPos> around(IntPos pos) {
        List<IntPos> around = new ArrayList<>(8);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    around.add(new IntPos(pos.x() + dx, pos.y(), pos.z() + dz));
                }
            }
        }
        return around;
    }

    static Surroundings surroundings(Level level) {
        return new Surroundings() {
            @Override
            public PanelProfile panelAt(IntPos pos) {
                BlockPos blockPos = toBlockPos(pos);
                return level.isLoaded(blockPos) ? profileOf(level.getBlockState(blockPos)) : null;
            }

            @Override
            public boolean isOpen(IntPos pos) {
                BlockPos blockPos = toBlockPos(pos);
                return !level.isLoaded(blockPos) || !level.getBlockState(blockPos).isCollisionShapeFullBlock(level, blockPos);
            }
        };
    }

    /**
     * @return how the surface of a wall panel runs, or {@code null} for anything else
     */
    static PanelProfile profileOf(BlockState state) {
        if (state == null) {
            return null;
        }
        if (state.getBlock() instanceof CurvedLedPanelBlock) {
            return CurvedLedPanelBlock.profileOf(state);
        }
        if (state.getBlock() instanceof LedPanelBlock && state.getValue(LedPanelBlock.FACING).getAxis().isHorizontal()) {
            return PanelProfile.flat(toFaceBasis(state.getValue(LedPanelBlock.FACING)));
        }
        return null;
    }

    private static boolean isCurved(PanelProfile profile) {
        return profile != null && profile.shape() != PanelProfile.Shape.FLAT;
    }

    // --- Flat screens ------------------------------------------------------------------------------------------------

    private static void rebuildFlat(Level level, BlockPos origin, Direction facing, boolean excludeOrigin) {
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

        LedPanelBlockEntity settings = findSettings(level, found);
        CraftronServerConfig config = CraftronServerConfig.get();
        for (SolvedScreen screen : MultiblockSolver.partitionScreens(
                basis, found, config.maxScreenWidth(), config.maxScreenHeight())) {
            applyStructure(level, screen.controllerPos(), screen.members(), screen.width(), screen.height(),
                    List.of(), settings);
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

    // --- Both --------------------------------------------------------------------------------------------------------

    /**
     * @return the screen among these panels whose page and settings are worth keeping most, or {@code null}
     */
    private static LedPanelBlockEntity findSettings(Level level, Set<IntPos> panels) {
        LedPanelBlockEntity best = null;
        int bestScore = -1;
        for (IntPos ip : panels) {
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
        return best;
    }

    private static void applyStructure(
            Level level,
            IntPos controllerPos,
            List<IntPos> members,
            int width,
            int height,
            List<PanelProfile> strip,
            LedPanelBlockEntity settings
    ) {
        BlockPos controllerBlockPos = toBlockPos(controllerPos);
        for (IntPos member : members) {
            BlockPos memberPos = toBlockPos(member);
            if (level.getBlockEntity(memberPos) instanceof LedPanelBlockEntity panel) {
                panel.setMultiblockStructure(
                        controllerBlockPos,
                        memberPos.equals(controllerBlockPos),
                        width,
                        height,
                        strip,
                        settings
                );
            }
        }
    }

    static IntPos toIntPos(BlockPos pos) {
        return new IntPos(pos.getX(), pos.getY(), pos.getZ());
    }

    static BlockPos toBlockPos(IntPos pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }
}

package io.github.mnaputra.craftron.videotron;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-math multiblock rectangle solver for planar LED Videotron displays across all 6 faces
 * (walls, floors, and ceilings). Designed independently of Minecraft world objects for fast
 * deterministic JUnit verification.
 */
public final class MultiblockSolver {
    public static final int MAX_WIDTH = 24;
    public static final int MAX_HEIGHT = 16;

    private MultiblockSolver() {}

    /**
     * Right-handed local basis for each of the 6 Minecraft block faces.
     * Invariant: {@code right x up == normal}, guaranteeing front-facing CCW quads
     * and unmirrored web pages on walls, floors, and ceilings.
     */
    public enum FaceBasis {
        NORTH(0, 0, -1, -1, 0, 0, 0, 1, 0),
        SOUTH(0, 0, 1, 1, 0, 0, 0, 1, 0),
        EAST(1, 0, 0, 0, 0, -1, 0, 1, 0),
        WEST(-1, 0, 0, 0, 0, 1, 0, 1, 0),
        UP(0, 1, 0, 1, 0, 0, 0, 0, -1),
        DOWN(0, -1, 0, 1, 0, 0, 0, 0, 1);

        public final int nx, ny, nz;
        public final int rx, ry, rz;
        public final int ux, uy, uz;

        FaceBasis(int nx, int ny, int nz, int rx, int ry, int rz, int ux, int uy, int uz) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.ux = ux;
            this.uy = uy;
            this.uz = uz;
        }

        public int planeCoord(IntPos pos) {
            return pos.x() * nx + pos.y() * ny + pos.z() * nz;
        }

        public int uCoord(IntPos pos) {
            return pos.x() * rx + pos.y() * ry + pos.z() * rz;
        }

        public int vCoord(IntPos pos) {
            return pos.x() * ux + pos.y() * uy + pos.z() * uz;
        }

        public IntPos offset(IntPos origin, int du, int dv) {
            return new IntPos(
                    origin.x() + rx * du + ux * dv,
                    origin.y() + ry * du + uy * dv,
                    origin.z() + rz * du + uz * dv
            );
        }
    }

    public record IntPos(int x, int y, int z) {}

    public record SolvedScreen(
            IntPos controllerPos,
            FaceBasis basis,
            int width,
            int height,
            List<IntPos> members
    ) {}

    /**
     * Solves the maximal valid rectangular multiblock screen containing {@code seed}
     * within the given set of coplanar LED panel positions sharing the same {@code basis}.
     * The canonical controller is always the bottom-left corner {@code (minU, minV)} in local screen space.
     */
    public static SolvedScreen solveRectangleContaining(IntPos seed, FaceBasis basis, Set<IntPos> allSameFacePanels) {
        return solveRectangleContaining(seed, basis, allSameFacePanels, MAX_WIDTH, MAX_HEIGHT);
    }

    /**
     * @param maxWidth  screen width limit, at most {@link #MAX_WIDTH}
     * @param maxHeight screen height limit, at most {@link #MAX_HEIGHT}
     */
    public static SolvedScreen solveRectangleContaining(
            IntPos seed, FaceBasis basis, Set<IntPos> allSameFacePanels, int maxWidth, int maxHeight
    ) {
        if (!allSameFacePanels.contains(seed)) {
            return new SolvedScreen(seed, basis, 1, 1, List.of(seed));
        }

        int targetPlane = basis.planeCoord(seed);

        // Flood-fill only panels on the exact same plane connected 4-directionally in (u, v)
        Set<IntPos> component = new HashSet<>();
        ArrayDeque<IntPos> queue = new ArrayDeque<>();
        component.add(seed);
        queue.add(seed);

        int maxVisited = MAX_WIDTH * MAX_HEIGHT * 2;
        while (!queue.isEmpty() && component.size() < maxVisited) {
            IntPos curr = queue.poll();
            IntPos[] neighbors = {
                    basis.offset(curr, 1, 0),
                    basis.offset(curr, -1, 0),
                    basis.offset(curr, 0, 1),
                    basis.offset(curr, 0, -1)
            };
            for (IntPos next : neighbors) {
                if (!component.contains(next)
                        && allSameFacePanels.contains(next)
                        && basis.planeCoord(next) == targetPlane) {
                    component.add(next);
                    queue.add(next);
                }
            }
        }

        // Index component by local (u, v)
        Map<Long, IntPos> uvMap = new HashMap<>(component.size() * 2);
        int minU = Integer.MAX_VALUE, maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE, maxV = Integer.MIN_VALUE;
        for (IntPos p : component) {
            int u = basis.uCoord(p);
            int v = basis.vCoord(p);
            uvMap.put(packUV(u, v), p);
            if (u < minU) minU = u;
            if (u > maxU) maxU = u;
            if (v < minV) minV = v;
            if (v > maxV) maxV = v;
        }

        int seedU = basis.uCoord(seed);
        int seedV = basis.vCoord(seed);

        // Fast path: if entire component is already a filled rectangle within size bounds
        int compW = maxU - minU + 1;
        int compH = maxV - minV + 1;
        if (compW <= maxWidth && compH <= maxHeight && component.size() == compW * compH) {
            return buildResult(uvMap, basis, minU, minV, compW, compH);
        }

        // General path: find largest filled rectangle covering (seedU, seedV) within maxWidth x maxHeight
        int bestArea = 1;
        int bestU0 = seedU, bestV0 = seedV, bestW = 1, bestH = 1;

        int loU = Math.max(minU, seedU - maxWidth + 1);
        int hiU = Math.min(maxU, seedU + maxWidth - 1);
        int loV = Math.max(minV, seedV - maxHeight + 1);
        int hiV = Math.min(maxV, seedV + maxHeight - 1);

        for (int u0 = loU; u0 <= seedU; u0++) {
            for (int v0 = loV; v0 <= seedV; v0++) {
                if (!uvMap.containsKey(packUV(u0, v0))) {
                    continue;
                }
                int maxW = Math.min(maxWidth, hiU - u0 + 1);
                for (int h = 1; h <= Math.min(maxHeight, hiV - v0 + 1); h++) {
                    int rowV = v0 + h - 1;
                    int rowW = 0;
                    while (rowW < maxW && uvMap.containsKey(packUV(u0 + rowW, rowV))) {
                        rowW++;
                    }
                    maxW = rowW;
                    if (maxW == 0) {
                        break;
                    }
                    if (rowV >= seedV && (u0 + maxW - 1) >= seedU) {
                        int area = maxW * h;
                        if (area > bestArea
                                || (area == bestArea && (u0 < bestU0 || (u0 == bestU0 && v0 < bestV0)))) {
                            bestArea = area;
                            bestU0 = u0;
                            bestV0 = v0;
                            bestW = maxW;
                            bestH = h;
                        }
                    }
                }
            }
        }

        return buildResult(uvMap, basis, bestU0, bestV0, bestW, bestH);
    }

    /**
     * Partitions an arbitrary set of connected panels into non-overlapping rectangular screens
     * (useful when breaking a panel splits a Videotron into multiple pieces).
     */
    public static List<SolvedScreen> partitionScreens(FaceBasis basis, Set<IntPos> panels) {
        return partitionScreens(basis, panels, MAX_WIDTH, MAX_HEIGHT);
    }

    public static List<SolvedScreen> partitionScreens(FaceBasis basis, Set<IntPos> panels, int maxWidth, int maxHeight) {
        Set<IntPos> remaining = new HashSet<>(panels);
        List<SolvedScreen> results = new ArrayList<>();

        while (!remaining.isEmpty()) {
            IntPos nextSeed = remaining.stream()
                    .min(Comparator.comparingInt(basis::uCoord).thenComparingInt(basis::vCoord))
                    .orElseThrow();
            SolvedScreen solved = solveRectangleContaining(nextSeed, basis, remaining, maxWidth, maxHeight);
            results.add(solved);
            solved.members().forEach(remaining::remove);
        }
        return results;
    }

    private static SolvedScreen buildResult(
            Map<Long, IntPos> uvMap,
            FaceBasis basis,
            int u0,
            int v0,
            int width,
            int height
    ) {
        IntPos controller = uvMap.get(packUV(u0, v0));
        List<IntPos> members = new ArrayList<>(width * height);
        for (int dv = 0; dv < height; dv++) {
            for (int du = 0; du < width; du++) {
                members.add(uvMap.get(packUV(u0 + du, v0 + dv)));
            }
        }
        return new SolvedScreen(controller, basis, width, height, List.copyOf(members));
    }

    private static long packUV(int u, int v) {
        return (((long) u) << 32) | (v & 0xFFFFFFFFL);
    }
}

package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;

/**
 * Pure-math projector converting a 3D world hit point on any LED panel face into normalized
 * screen UV coordinates {@code [0..1]} (top-left origin) and Chromium viewport pixel coordinates.
 */
public final class VideotronRaycast {
    private VideotronRaycast() {}

    public record HitUV(double u, double v, int pixelX, int pixelY) {}

    /**
     * Projects a world hit point {@code (hitX, hitY, hitZ)} onto the Videotron plane defined by
     * its bottom-left controller block, facing basis, and block dimensions.
     */
    public static HitUV projectHit(
            IntPos controllerPos,
            FaceBasis basis,
            int screenWidthBlocks,
            int screenHeightBlocks,
            double hitX,
            double hitY,
            double hitZ,
            int viewportWidth,
            int viewportHeight
    ) {
        double ox = controllerPos.x() + 0.5 + basis.nx * 0.5 - basis.rx * 0.5 - basis.ux * 0.5;
        double oy = controllerPos.y() + 0.5 + basis.ny * 0.5 - basis.ry * 0.5 - basis.uy * 0.5;
        double oz = controllerPos.z() + 0.5 + basis.nz * 0.5 - basis.rz * 0.5 - basis.uz * 0.5;

        double dx = hitX - ox;
        double dy = hitY - oy;
        double dz = hitZ - oz;

        double uBlocks = dx * basis.rx + dy * basis.ry + dz * basis.rz;
        double vBlocks = dx * basis.ux + dy * basis.uy + dz * basis.uz;

        double u = clamp01(uBlocks / Math.max(1, screenWidthBlocks));
        double v = clamp01(1.0 - (vBlocks / Math.max(1, screenHeightBlocks)));

        int px = (int) Math.round(u * Math.max(1, viewportWidth - 1));
        int py = (int) Math.round(v * Math.max(1, viewportHeight - 1));
        return new HitUV(u, v, px, py);
    }

    private static double clamp01(double value) {
        if (value < 0.0) return 0.0;
        if (value > 1.0) return 1.0;
        return value;
    }
}

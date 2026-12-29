package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Facet;
import io.github.mnaputra.craftron.videotron.ScreenPlacement.Vector;

/**
 * Pure-math projector converting a 3D world hit point on any LED panel face into normalized
 * screen UV coordinates {@code [0..1]} (top-left origin) and Chromium viewport pixel coordinates.
 */
public final class VideotronRaycast {
    /**
     * The outline of a curved panel is made of boxes that reach a little in front of its surface, so the line of sight
     * may go on through at most the diagonal of a block.
     */
    private static final double MAX_OUTLINE_DEPTH = Math.sqrt(3);
    private static final double TOLERANCE = 1.0e-3;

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

        double u = uBlocks / Math.max(1, screenWidthBlocks);
        double v = 1.0 - (vBlocks / Math.max(1, screenHeightBlocks));
        return hitAt(u, v, viewportWidth, viewportHeight);
    }

    /**
     * Follows the line of sight through a hit on the outline of a screen's panel to the screen's surface, which may
     * consist of many pieces at different angles.
     *
     * @return {@code null} if the player does not look at the front of the screen there
     */
    public static HitUV intersect(
            ScreenPlacement screen,
            double eyeX, double eyeY, double eyeZ,
            double hitX, double hitY, double hitZ,
            int viewportWidth,
            int viewportHeight
    ) {
        Vector eye = new Vector(eyeX, eyeY, eyeZ);
        Vector toHit = new Vector(hitX, hitY, hitZ).minus(eye);
        double hitDistance = toHit.length();
        if (hitDistance < 1.0e-6) {
            return null;
        }
        Vector direction = toHit.times(1 / hitDistance);

        double nearest = hitDistance + MAX_OUTLINE_DEPTH;
        HitUV result = null;
        for (Facet facet : screen.facets()) {
            double approach = -direction.dot(facet.normal());
            if (Math.abs(approach) < 1.0e-6) {
                continue; // Seen exactly from the side
            }
            double distance = eye.minus(facet.origin()).dot(facet.normal()) / approach;
            Vector onSurface = eye.plus(direction.times(distance)).minus(facet.origin());
            double s = onSurface.dot(facet.right());
            double t = onSurface.dot(facet.up());
            if (distance >= hitDistance - TOLERANCE && distance < nearest
                    && s >= -TOLERANCE && s <= facet.width() + TOLERANCE
                    && t >= -TOLERANCE && t <= screen.height() + TOLERANCE) {
                nearest = distance;
                // Coming through from behind means that the player looks at the casing
                result = approach < 0 ? null : hitAt(
                        (facet.start() + s) / screen.length(), 1.0 - t / screen.height(), viewportWidth, viewportHeight);
            }
        }
        return result;
    }

    private static HitUV hitAt(double unclampedU, double unclampedV, int viewportWidth, int viewportHeight) {
        double u = clamp01(unclampedU);
        double v = clamp01(unclampedV);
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

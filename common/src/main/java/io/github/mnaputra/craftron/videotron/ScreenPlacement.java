package io.github.mnaputra.craftron.videotron;

import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.IntPos;

/**
 * Pure-math world placement of a Videotron's glowing rectangle, anchored at its bottom-left corner.
 */
public record ScreenPlacement(double originX, double originY, double originZ, FaceBasis basis, int width, int height) {

    public static ScreenPlacement of(IntPos controllerPos, FaceBasis basis, int widthBlocks, int heightBlocks) {
        return new ScreenPlacement(
                controllerPos.x() + 0.5 + (basis.nx - basis.rx - basis.ux) * 0.5,
                controllerPos.y() + 0.5 + (basis.ny - basis.ry - basis.uy) * 0.5,
                controllerPos.z() + 0.5 + (basis.nz - basis.rz - basis.uz) * 0.5,
                basis,
                Math.max(1, widthBlocks),
                Math.max(1, heightBlocks)
        );
    }

    public double centerX() {
        return pointX(0.5, 0.5);
    }

    public double centerZ() {
        return pointZ(0.5, 0.5);
    }

    public double centerY() {
        return pointY(0.5, 0.5);
    }

    /**
     * Distance to the nearest point of the screen, so standing beside one edge of a wide wall counts as close.
     */
    public double distanceTo(double x, double y, double z) {
        double dx = x - originX;
        double dy = y - originY;
        double dz = z - originZ;
        double u = dx * basis.rx + dy * basis.ry + dz * basis.rz;
        double v = dx * basis.ux + dy * basis.uy + dz * basis.uz;
        double n = dx * basis.nx + dy * basis.ny + dz * basis.nz;
        double du = u - Math.clamp(u, 0.0, width);
        double dv = v - Math.clamp(v, 0.0, height);
        return Math.sqrt(du * du + dv * dv + n * n);
    }

    /**
     * Whether every corner lies behind the camera plane, meaning no part can be visible at any FOV.
     */
    public boolean isEntirelyBehind(
            double eyeX, double eyeY, double eyeZ,
            double forwardX, double forwardY, double forwardZ
    ) {
        for (int corner = 0; corner < 4; corner++) {
            double u = corner & 1;
            double v = corner >> 1;
            double dot = (pointX(u, v) - eyeX) * forwardX
                    + (pointY(u, v) - eyeY) * forwardY
                    + (pointZ(u, v) - eyeZ) * forwardZ;
            if (dot >= 0.0) {
                return false;
            }
        }
        return true;
    }

    private double pointX(double u, double v) {
        return originX + basis.rx * width * u + basis.ux * height * v;
    }

    private double pointY(double u, double v) {
        return originY + basis.ry * width * u + basis.uy * height * v;
    }

    private double pointZ(double u, double v) {
        return originZ + basis.rz * width * u + basis.uz * height * v;
    }
}

package io.github.mnaputra.craftron.browser;

/**
 * Translates Minecraft's wheel movement (positive = up) into the AWT wheel rotation handed to JCEF.
 */
public final class WheelRotation {
    private static final double ROTATION_PER_NOTCH = 3.0;

    private WheelRotation() {}

    /**
     * AWT counts down as positive and Chromium counts up as positive, but the bundled JCEF ({@code 152.0.6}) passes
     * the AWT value on unconverted, so it has to be positive for up. Windows keeps the opposite sign that QA signed
     * off. JCEF converts the value itself on every platform since java-cef commit {@code 97f09c6}: recheck the
     * direction everywhere when upgrading jcefmaven.
     *
     * @param osName value of the {@code os.name} system property
     */
    public static int toAwtRotation(double deltaY, String osName) {
        int rotation = (int) Math.round(-deltaY * ROTATION_PER_NOTCH);
        if (rotation == 0) {
            rotation = deltaY > 0 ? -1 : 1;
        }
        return osName.startsWith("Windows") ? rotation : -rotation;
    }
}

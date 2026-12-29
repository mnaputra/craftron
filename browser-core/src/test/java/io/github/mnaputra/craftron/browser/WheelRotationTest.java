package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WheelRotationTest {
    @ParameterizedTest
    @DisplayName("Wheel up is positive and wheel down negative, except on Windows")
    @CsvSource({
            "Linux,       1,  3",
            "Linux,      -1, -3",
            "Linux,       5,  15",
            "Linux,      -5, -15",
            "Mac OS X,    1,  3",
            "Mac OS X,   -1, -3",
            "Windows 10,  1, -3",
            "Windows 10, -1,  3",
            "Windows 11,  5, -15",
            "Windows 11, -5,  15"
    })
    void directionDependsOnPlatform(String osName, double deltaY, int expected) {
        assertEquals(expected, WheelRotation.toAwtRotation(deltaY, osName));
    }

    @ParameterizedTest
    @DisplayName("Tiny touchpad movements still scroll, in the same direction as large ones")
    @CsvSource({
            "Linux,       0.1,  1",
            "Linux,      -0.1, -1",
            "Windows 11,  0.1, -1",
            "Windows 11, -0.1,  1"
    })
    void tinyMovementsAreNotLost(String osName, double deltaY, int expected) {
        assertEquals(expected, WheelRotation.toAwtRotation(deltaY, osName));
    }
}

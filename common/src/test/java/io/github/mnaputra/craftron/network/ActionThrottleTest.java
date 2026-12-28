package io.github.mnaputra.craftron.network;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionThrottleTest {
    private static final UUID PLAYER = new UUID(0, 1);

    @Test
    void normalUseIsNeverLimited() {
        ActionThrottle throttle = new ActionThrottle();
        for (int i = 0; i < 1_000; i++) {
            assertTrue(throttle.allow(PLAYER, i * 100L));
        }
    }

    @Test
    void floodsAreCutOffPerPlayerAndRecover() {
        ActionThrottle throttle = new ActionThrottle();
        int allowed = 0;
        for (int i = 0; i < 1_000; i++) {
            allowed += throttle.allow(PLAYER, 0) ? 1 : 0;
        }
        assertTrue(allowed >= 15 && allowed <= 100, "allowed " + allowed);
        assertFalse(throttle.allow(PLAYER, 0));
        assertTrue(throttle.allow(new UUID(0, 2), 0));
        assertTrue(throttle.allow(PLAYER, 1_000));
    }
}

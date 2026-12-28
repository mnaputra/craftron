package io.github.mnaputra.craftron.network;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Drops packets of players sending far more than the mod ever does, since each may be passed on to many others.
 */
final class ActionThrottle {
    private static final double PER_SECOND = 20;
    private static final double BURST = 60;
    private static final int CLEANUP_SIZE = 256;

    private final Map<UUID, Allowance> allowances = new HashMap<>();

    private static final class Allowance {
        private double tokens = BURST;
        private long updatedMs;
    }

    boolean allow(UUID player, long nowMs) {
        if (allowances.size() >= CLEANUP_SIZE) {
            // Everyone idle long enough has a full allowance again, just like a new entry
            allowances.values().removeIf(a -> nowMs - a.updatedMs > BURST / PER_SECOND * 1000);
        }
        Allowance allowance = allowances.computeIfAbsent(player, p -> {
            Allowance created = new Allowance();
            created.updatedMs = nowMs;
            return created;
        });
        allowance.tokens = Math.min(BURST, allowance.tokens + (nowMs - allowance.updatedMs) / 1000.0 * PER_SECOND);
        allowance.updatedMs = nowMs;
        if (allowance.tokens < 1) {
            return false;
        }
        allowance.tokens--;
        return true;
    }
}

package io.github.mnaputra.craftron;

import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.platform.CraftronServices;

/**
 * Shared initialization entrypoint called by both Fabric and NeoForge bootstrappers.
 */
public final class CraftronCommon {
    private CraftronCommon() {}

    public static void init() {
        CraftronConstants.LOGGER.info(
                "Initializing {} on {} (environment={})",
                CraftronConstants.MOD_NAME,
                CraftronServices.PLATFORM.getPlatformName(),
                CraftronServices.PLATFORM.isClientEnvironment() ? "CLIENT" : "SERVER"
        );
        CraftronServerConfig.get(); // Lets server owners find the file after the first start
    }
}

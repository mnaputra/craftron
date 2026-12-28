package io.github.mnaputra.craftron.platform;

import io.github.mnaputra.craftron.CraftronConstants;

import java.util.ServiceLoader;

public final class CraftronServices {
    public static final IPlatformHelper PLATFORM = load(IPlatformHelper.class);

    private CraftronServices() {}

    private static <T> T load(Class<T> clazz) {
        T service = ServiceLoader.load(clazz)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Failed to load platform service for " + clazz.getName()));
        CraftronConstants.LOGGER.debug("Loaded {} for {}", service.getClass().getName(), clazz.getSimpleName());
        return service;
    }
}

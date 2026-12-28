package io.github.mnaputra.craftron.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.nio.file.Path;

/**
 * Loader-agnostic platform bridge implemented by Fabric and NeoForge adapters.
 */
public interface IPlatformHelper {

    String getPlatformName();

    boolean isClientEnvironment();

    Path getGameDirectory();

    void sendToServer(CustomPacketPayload payload);
}

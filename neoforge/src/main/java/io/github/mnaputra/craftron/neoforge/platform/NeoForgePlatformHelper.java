package io.github.mnaputra.craftron.neoforge.platform;

import io.github.mnaputra.craftron.platform.IPlatformHelper;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.nio.file.Path;

public final class NeoForgePlatformHelper implements IPlatformHelper {

    @Override
    public String getPlatformName() {
        return "NeoForge";
    }

    @Override
    public boolean isClientEnvironment() {
        return FMLEnvironment.getDist() == Dist.CLIENT;
    }

    @Override
    public Path getGameDirectory() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        if (isClientEnvironment()) {
            ClientPacketDistributor.sendToServer(payload);
        }
    }
}

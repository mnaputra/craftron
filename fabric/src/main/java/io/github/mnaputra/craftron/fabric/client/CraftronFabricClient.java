package io.github.mnaputra.craftron.fabric.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.CraftronClient;
import io.github.mnaputra.craftron.client.LedPanelBlockEntityRenderer;
import io.github.mnaputra.craftron.client.LedPanelRenderState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;

public final class CraftronFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        CraftronClient.init();

        BlockEntityRendererProvider<LedPanelBlockEntity, LedPanelRenderState> provider = LedPanelBlockEntityRenderer::new;
        Registry.register(
                BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                CraftronConstants.id("led_panel"),
                provider
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> CraftronClient.onClientTick());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CraftronClient.onWorldUnload());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> CraftronClient.onClientStopping());
    }
}

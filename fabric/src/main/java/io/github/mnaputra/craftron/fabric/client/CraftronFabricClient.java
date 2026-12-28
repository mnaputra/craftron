package io.github.mnaputra.craftron.fabric.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.CraftronClient;
import io.github.mnaputra.craftron.client.LedPanelBlockEntityRenderer;
import io.github.mnaputra.craftron.client.LedPanelRenderState;
import io.github.mnaputra.craftron.network.CraftronNetwork;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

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

        CraftronNetwork.CLIENTBOUND.forEach(CraftronFabricClient::registerHandler);
        ClientTickEvents.END_CLIENT_TICK.register(client -> CraftronClient.onClientTick());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CraftronClient.onWorldUnload());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> CraftronClient.onClientStopping());
    }

    private static <T extends CustomPacketPayload> void registerHandler(CraftronNetwork.Clientbound<T> payload) {
        ClientPlayNetworking.registerGlobalReceiver(payload.type(), (received, context) ->
                context.client().execute(() -> payload.handler().accept(received)));
    }
}

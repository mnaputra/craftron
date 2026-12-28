package io.github.mnaputra.craftron.neoforge.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.CraftronClient;
import io.github.mnaputra.craftron.client.LedPanelBlockEntityRenderer;
import io.github.mnaputra.craftron.client.LedPanelRenderState;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CraftronNeoForgeClient {
    private static final DeferredRegister<BlockEntityRendererProvider<?, ?>> BLOCK_ENTITY_RENDERERS =
            DeferredRegister.create(ClientRegistries.BLOCK_ENTITY_RENDERER, CraftronConstants.MOD_ID);

    static {
        BLOCK_ENTITY_RENDERERS.register("led_panel", () ->
                (BlockEntityRendererProvider<LedPanelBlockEntity, LedPanelRenderState>) LedPanelBlockEntityRenderer::new);
    }

    private CraftronNeoForgeClient() {}

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITY_RENDERERS.register(modEventBus);
        modEventBus.addListener((FMLClientSetupEvent event) -> CraftronClient.init());

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> CraftronClient.onClientTick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> CraftronClient.onWorldUnload());
        NeoForge.EVENT_BUS.addListener((GameShuttingDownEvent event) -> CraftronClient.onClientStopping());
    }
}

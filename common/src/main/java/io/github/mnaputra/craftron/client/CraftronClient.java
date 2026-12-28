package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared client initialization and lifecycle hooks invoked by Fabric and NeoForge client entrypoints.
 */
public final class CraftronClient {
    private static int cleanupCounter = 0;

    private CraftronClient() {}

    public static void init() {
        CraftronClientHooks.registerHandlers(
                controllerPos -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.level == null) return;
                    BlockEntity be = mc.level.getBlockEntity(controllerPos);
                    if (be instanceof LedPanelBlockEntity panel) {
                        mc.gui.setScreen(new VideotronControlScreen(panel.resolveController()));
                    }
                },
                controllerPos -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.level == null) return;
                    BlockEntity be = mc.level.getBlockEntity(controllerPos);
                    if (be instanceof LedPanelBlockEntity panel) {
                        mc.gui.setScreen(new VideotronKeyboardScreen(panel.resolveController()));
                    }
                },
                (controllerPos, hitLocation) ->
                        VideotronInteractionManager.getInstance().handleDirectClick(controllerPos, hitLocation)
        );
        CraftronConstants.LOGGER.info("Craftron client initialized (M2 direct interaction enabled).");
    }

    public static void onClientTick() {
        VideotronInteractionManager.getInstance().tickHover();
        if (++cleanupCounter >= 40) {
            cleanupCounter = 0;
            VideotronClientManager.getInstance().tickCleanup();
        }
    }

    public static void onWorldUnload() {
        VideotronClientManager.getInstance().clearAllDisplays();
    }

    public static void onClientStopping() {
        VideotronClientManager.getInstance().shutdown();
    }
}

package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared client initialization and lifecycle hooks invoked by Fabric and NeoForge client entrypoints.
 */
public final class CraftronClient {
    private static int tickCounter = 0;

    private CraftronClient() {}

    public static void init() {
        CraftronClientHooks.registerOpenScreenHandler(controllerPos -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                return;
            }
            BlockEntity be = mc.level.getBlockEntity(controllerPos);
            if (be instanceof LedPanelBlockEntity panel) {
                LedPanelBlockEntity controller = panel.resolveController();
                mc.gui.setScreen(new VideotronControlScreen(controller));
            }
        });
        CraftronConstants.LOGGER.info("Craftron client initialized.");
    }

    public static void onClientTick() {
        if (++tickCounter >= 40) {
            tickCounter = 0;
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

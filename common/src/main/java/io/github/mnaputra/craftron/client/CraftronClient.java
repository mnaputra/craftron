package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.config.NavigationRules;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared client initialization and lifecycle hooks invoked by Fabric and NeoForge client entrypoints.
 */
public final class CraftronClient {
    private static final int SESSION_UPDATE_TICKS = 5;
    private static int sessionTickCounter = 0;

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
        CraftronClientHooks.registerSyncReceiver(new VideotronSyncReceiver());
        CraftronConstants.LOGGER.info("Craftron client initialized (spatial audio, shared screens).");
    }

    public static void onClientTick() {
        VideotronInteractionManager.getInstance().tickHover();
        VideotronClientManager manager = VideotronClientManager.getInstance();
        if (++sessionTickCounter >= SESSION_UPDATE_TICKS || manager.isPauseStateOutdated()) {
            sessionTickCounter = 0;
            manager.tickSessions();
        }
    }

    public static void onWorldUnload() {
        VideotronClientManager manager = VideotronClientManager.getInstance();
        manager.clearAllDisplays();
        manager.setNavigationRules(NavigationRules.DEFAULTS);
        manager.resetMediaCapabilities();
    }

    public static void onClientStopping() {
        VideotronClientManager.getInstance().shutdown();
    }
}

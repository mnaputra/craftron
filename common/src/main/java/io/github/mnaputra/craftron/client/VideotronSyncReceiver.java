package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.network.HostRelayInputPayload;
import io.github.mnaputra.craftron.network.SyncPagePayload;
import io.github.mnaputra.craftron.network.SyncPlaybackPayload;
import io.github.mnaputra.craftron.network.SyncRulesPayload;
import io.github.mnaputra.craftron.network.SyncScrollPayload;
import io.github.mnaputra.craftron.network.SyncStreamSessionPayload;
import io.github.mnaputra.craftron.network.VideotronServer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Writes what the server says about shared screens into this client's block entities, where
 * {@link io.github.mnaputra.craftron.sync.DisplaySync} picks it up.
 */
final class VideotronSyncReceiver implements CraftronClientHooks.SyncReceiver {

    /**
     * @return the panel, or {@code null} if its chunk is not here yet; the chunk will bring the current state along
     */
    private static LedPanelBlockEntity panelAt(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getBlockEntity(pos) instanceof LedPanelBlockEntity panel ? panel : null;
    }

    @Override
    public void onPage(SyncPagePayload payload) {
        LedPanelBlockEntity panel = panelAt(payload.controllerPos());
        if (panel != null) {
            panel.shared().mirrorPage(payload.revision(), payload.url(), payload.author());
            if (payload.rejected()) {
                VideotronClientManager.getInstance().returnToSharedPage(payload.controllerPos());
            }
        }
    }

    @Override
    public void onPlayback(SyncPlaybackPayload payload) {
        LedPanelBlockEntity panel = panelAt(payload.controllerPos());
        if (panel != null && panel.shared().revision() == payload.revision()) {
            panel.shared().mirrorPlayback(
                    payload.playing(), payload.timeSeconds(), payload.rate(), payload.leader(), VideotronServer.now());
        }
    }

    @Override
    public void onScroll(SyncScrollPayload payload) {
        LedPanelBlockEntity panel = panelAt(payload.controllerPos());
        if (panel != null && panel.shared().revision() == payload.revision()) {
            panel.shared().setScroll(payload.x(), payload.y());
        }
    }

    @Override
    public void onRules(SyncRulesPayload payload) {
        VideotronClientManager manager = VideotronClientManager.getInstance();
        manager.setNavigationRules(payload.rules());
        manager.setStreamCapabilities(payload.allowModeBStreaming(), payload.allowModeBRemoteInput());
        manager.setMediaCapabilities(
                payload.enableMediaSignage(),
                payload.mediaHttpPort(),
                payload.mediaPublicBaseUrl(),
                payload.maxMediaFileMb(),
                payload.enableCinemaPlayer()
        );
    }

    @Override
    public void onStreamSession(SyncStreamSessionPayload payload) {
        VideotronClientManager.getInstance().onStreamSession(payload);
    }

    @Override
    public void onHostRelayInput(HostRelayInputPayload payload) {
        VideotronClientManager.getInstance().applyHostRelayInput(payload);
    }
}

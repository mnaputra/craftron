package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.network.HostRelayInputPayload;
import io.github.mnaputra.craftron.network.SyncPagePayload;
import io.github.mnaputra.craftron.network.SyncPlaybackPayload;
import io.github.mnaputra.craftron.network.SyncRulesPayload;
import io.github.mnaputra.craftron.network.SyncScrollPayload;
import io.github.mnaputra.craftron.network.SyncStreamSessionPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Safe client-side hooks invoked from common block/item interaction code without loading
 * client-only classes on a dedicated server.
 */
public final class CraftronClientHooks {
    private static volatile Consumer<BlockPos> openVideotronScreenHandler = pos -> {};
    private static volatile Consumer<BlockPos> openKeyboardScreenHandler = pos -> {};
    private static volatile BiConsumer<BlockPos, Vec3> clickSurfaceHandler = (pos, hitLoc) -> {};

    private static volatile SyncReceiver syncReceiver = null;

    private CraftronClientHooks() {}

    /** Handles what the server says about shared screens. */
    public interface SyncReceiver {
        void onPage(SyncPagePayload payload);

        void onPlayback(SyncPlaybackPayload payload);

        void onScroll(SyncScrollPayload payload);

        void onRules(SyncRulesPayload payload);

        void onStreamSession(SyncStreamSessionPayload payload);

        void onHostRelayInput(HostRelayInputPayload payload);
    }

    public static void registerSyncReceiver(SyncReceiver receiver) {
        syncReceiver = receiver;
    }

    public static void receive(SyncPagePayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onPage(payload);
        }
    }

    public static void receive(SyncPlaybackPayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onPlayback(payload);
        }
    }

    public static void receive(SyncScrollPayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onScroll(payload);
        }
    }

    public static void receive(SyncRulesPayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onRules(payload);
        }
    }

    public static void receive(SyncStreamSessionPayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onStreamSession(payload);
        }
    }

    public static void receive(HostRelayInputPayload payload) {
        if (syncReceiver != null) {
            syncReceiver.onHostRelayInput(payload);
        }
    }

    public static void registerHandlers(
            Consumer<BlockPos> openControl,
            Consumer<BlockPos> openKeyboard,
            BiConsumer<BlockPos, Vec3> clickSurface
    ) {
        openVideotronScreenHandler = openControl != null ? openControl : pos -> {};
        openKeyboardScreenHandler = openKeyboard != null ? openKeyboard : pos -> {};
        clickSurfaceHandler = clickSurface != null ? clickSurface : (pos, hit) -> {};
    }

    public static void openVideotronScreen(BlockPos controllerPos) {
        openVideotronScreenHandler.accept(controllerPos);
    }

    public static void openKeyboardScreen(BlockPos controllerPos) {
        openKeyboardScreenHandler.accept(controllerPos);
    }

    public static void clickVideotronSurface(BlockPos controllerPos, Vec3 hitLocation) {
        clickSurfaceHandler.accept(controllerPos, hitLocation);
    }
}

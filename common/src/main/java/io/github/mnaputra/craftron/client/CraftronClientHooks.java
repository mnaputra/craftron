package io.github.mnaputra.craftron.client;

import net.minecraft.core.BlockPos;

import java.util.function.Consumer;

/**
 * Safe client-side hook invoked from common block interaction code without referencing client-only
 * classes on a dedicated server.
 */
public final class CraftronClientHooks {
    private static volatile Consumer<BlockPos> openVideotronScreenHandler = pos -> {};

    private CraftronClientHooks() {}

    public static void registerOpenScreenHandler(Consumer<BlockPos> handler) {
        openVideotronScreenHandler = handler != null ? handler : pos -> {};
    }

    public static void openVideotronScreen(BlockPos controllerPos) {
        openVideotronScreenHandler.accept(controllerPos);
    }
}

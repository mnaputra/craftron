package io.github.mnaputra.craftron.client;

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

    private CraftronClientHooks() {}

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

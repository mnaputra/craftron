package io.github.mnaputra.craftron.registry;

import io.github.mnaputra.craftron.block.CurvedLedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Shared holders populated by the active mod loader (Fabric or NeoForge) during initialization.
 */
public final class CraftronRegistry {
    private static Supplier<LedPanelBlock> ledPanelBlock;
    private static Supplier<BlockItem> ledPanelItem;
    private static Supplier<CurvedLedPanelBlock> curvedLedPanelBlock;
    private static Supplier<BlockItem> curvedLedPanelItem;
    private static Supplier<VideotronRemoteItem> videotronRemoteItem;
    private static Supplier<BlockEntityType<LedPanelBlockEntity>> ledPanelBlockEntityType;

    private CraftronRegistry() {}

    public static void bind(
            Supplier<LedPanelBlock> blockSupplier,
            Supplier<BlockItem> itemSupplier,
            Supplier<CurvedLedPanelBlock> curvedBlockSupplier,
            Supplier<BlockItem> curvedItemSupplier,
            Supplier<VideotronRemoteItem> remoteSupplier,
            Supplier<BlockEntityType<LedPanelBlockEntity>> beTypeSupplier
    ) {
        ledPanelBlock = Objects.requireNonNull(blockSupplier, "blockSupplier");
        ledPanelItem = Objects.requireNonNull(itemSupplier, "itemSupplier");
        curvedLedPanelBlock = Objects.requireNonNull(curvedBlockSupplier, "curvedBlockSupplier");
        curvedLedPanelItem = Objects.requireNonNull(curvedItemSupplier, "curvedItemSupplier");
        videotronRemoteItem = Objects.requireNonNull(remoteSupplier, "remoteSupplier");
        ledPanelBlockEntityType = Objects.requireNonNull(beTypeSupplier, "beTypeSupplier");
    }

    public static LedPanelBlock ledPanelBlock() {
        return Objects.requireNonNull(ledPanelBlock, "CraftronRegistry not initialized").get();
    }

    public static BlockItem ledPanelItem() {
        return Objects.requireNonNull(ledPanelItem, "CraftronRegistry not initialized").get();
    }

    public static CurvedLedPanelBlock curvedLedPanelBlock() {
        return Objects.requireNonNull(curvedLedPanelBlock, "CraftronRegistry not initialized").get();
    }

    public static BlockItem curvedLedPanelItem() {
        return Objects.requireNonNull(curvedLedPanelItem, "CraftronRegistry not initialized").get();
    }

    public static VideotronRemoteItem videotronRemoteItem() {
        return Objects.requireNonNull(videotronRemoteItem, "CraftronRegistry not initialized").get();
    }

    public static BlockEntityType<LedPanelBlockEntity> ledPanelBlockEntityType() {
        return Objects.requireNonNull(ledPanelBlockEntityType, "CraftronRegistry not initialized").get();
    }
}

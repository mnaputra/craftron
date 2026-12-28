package io.github.mnaputra.craftron.registry;

import io.github.mnaputra.craftron.block.LedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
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
    private static Supplier<BlockEntityType<LedPanelBlockEntity>> ledPanelBlockEntityType;

    private CraftronRegistry() {}

    public static void bind(
            Supplier<LedPanelBlock> blockSupplier,
            Supplier<BlockItem> itemSupplier,
            Supplier<BlockEntityType<LedPanelBlockEntity>> beTypeSupplier
    ) {
        ledPanelBlock = Objects.requireNonNull(blockSupplier, "blockSupplier");
        ledPanelItem = Objects.requireNonNull(itemSupplier, "itemSupplier");
        ledPanelBlockEntityType = Objects.requireNonNull(beTypeSupplier, "beTypeSupplier");
    }

    public static LedPanelBlock ledPanelBlock() {
        return Objects.requireNonNull(ledPanelBlock, "CraftronRegistry not initialized").get();
    }

    public static BlockItem ledPanelItem() {
        return Objects.requireNonNull(ledPanelItem, "CraftronRegistry not initialized").get();
    }

    public static BlockEntityType<LedPanelBlockEntity> ledPanelBlockEntityType() {
        return Objects.requireNonNull(ledPanelBlockEntityType, "CraftronRegistry not initialized").get();
    }
}

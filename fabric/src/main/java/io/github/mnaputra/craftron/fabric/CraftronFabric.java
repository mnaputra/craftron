package io.github.mnaputra.craftron.fabric;

import io.github.mnaputra.craftron.CraftronCommon;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.registry.CraftronRegistry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;

public final class CraftronFabric implements ModInitializer {

    @Override
    public void onInitialize() {
        Identifier panelId = CraftronConstants.id("led_panel");
        Identifier remoteId = CraftronConstants.id("videotron_remote");

        LedPanelBlock ledPanelBlock = Registry.register(
                BuiltInRegistries.BLOCK,
                panelId,
                new LedPanelBlock(BlockBehaviour.Properties.of()
                        .setId(ResourceKey.create(Registries.BLOCK, panelId))
                        .strength(2.0f, 6.0f)
                        .sound(BlockSoundSets.METAL)
                        .lightLevel(state -> 12))
        );

        BlockItem ledPanelItem = Registry.register(
                BuiltInRegistries.ITEM,
                panelId,
                new BlockItem(ledPanelBlock, new Item.Properties()
                        .setId(ResourceKey.create(Registries.ITEM, panelId))
                        .useBlockDescriptionPrefix())
        );

        VideotronRemoteItem remoteItem = Registry.register(
                BuiltInRegistries.ITEM,
                remoteId,
                new VideotronRemoteItem(new Item.Properties()
                        .setId(ResourceKey.create(Registries.ITEM, remoteId))
                        .stacksTo(1))
        );

        BlockEntityType<LedPanelBlockEntity> ledPanelBeType = Registry.register(
                BuiltInRegistries.BLOCK_ENTITY_TYPE,
                panelId,
                FabricBlockEntityTypeBuilder.create(LedPanelBlockEntity::new, ledPanelBlock).build()
        );

        Registry.register(
                BuiltInRegistries.CREATIVE_MODE_TAB,
                CraftronConstants.id("main"),
                FabricCreativeModeTab.builder()
                        .title(Component.translatable("itemGroup.craftron.main"))
                        .icon(() -> new ItemStack(ledPanelItem))
                        .displayItems((params, output) -> {
                            output.accept(ledPanelItem);
                            output.accept(remoteItem);
                        })
                        .build()
        );

        CraftronRegistry.bind(() -> ledPanelBlock, () -> ledPanelItem, () -> remoteItem, () -> ledPanelBeType);

        PayloadTypeRegistry.serverboundPlay().register(
                UpdateVideotronPayload.TYPE,
                UpdateVideotronPayload.STREAM_CODEC
        );
        ServerPlayNetworking.registerGlobalReceiver(
                UpdateVideotronPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        UpdateVideotronPayload.handleOnServer(payload, context.player()))
        );

        CraftronCommon.init();
    }
}

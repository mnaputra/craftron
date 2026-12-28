package io.github.mnaputra.craftron.neoforge;

import io.github.mnaputra.craftron.CraftronCommon;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlock;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import io.github.mnaputra.craftron.neoforge.client.CraftronNeoForgeClient;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.registry.CraftronRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Set;

@Mod(CraftronConstants.MOD_ID)
public final class CraftronNeoForge {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CraftronConstants.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CraftronConstants.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CraftronConstants.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CraftronConstants.MOD_ID);

    public static final DeferredBlock<LedPanelBlock> LED_PANEL_BLOCK = BLOCKS.registerBlock(
            "led_panel",
            LedPanelBlock::new,
            () -> BlockBehaviour.Properties.of()
                    .strength(2.0f, 6.0f)
                    .sound(BlockSoundSets.METAL)
                    .lightLevel(state -> 12)
    );

    public static final DeferredItem<BlockItem> LED_PANEL_ITEM = ITEMS.registerSimpleBlockItem(LED_PANEL_BLOCK);

    public static final DeferredItem<VideotronRemoteItem> VIDEOTRON_REMOTE_ITEM = ITEMS.registerItem(
            "videotron_remote",
            VideotronRemoteItem::new,
            () -> new Item.Properties().stacksTo(1)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LedPanelBlockEntity>> LED_PANEL_BE_TYPE =
            BLOCK_ENTITIES.register("led_panel", () -> new BlockEntityType<>(
                    LedPanelBlockEntity::new,
                    Set.of(LED_PANEL_BLOCK.get())
            ));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.craftron.main"))
                    .icon(() -> new ItemStack(LED_PANEL_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(LED_PANEL_ITEM.get());
                        output.accept(VIDEOTRON_REMOTE_ITEM.get());
                    })
                    .build());

    public CraftronNeoForge(IEventBus modEventBus, Dist dist) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);

        CraftronRegistry.bind(LED_PANEL_BLOCK, LED_PANEL_ITEM, VIDEOTRON_REMOTE_ITEM, LED_PANEL_BE_TYPE);

        modEventBus.addListener(this::registerPayloads);
        if (dist == Dist.CLIENT) {
            CraftronNeoForgeClient.register(modEventBus);
        }

        CraftronCommon.init();
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("3");
        registrar.playToServer(
                UpdateVideotronPayload.TYPE,
                UpdateVideotronPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        UpdateVideotronPayload.handleOnServer(payload, serverPlayer);
                    }
                })
        );
    }
}

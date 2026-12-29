package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.client.CraftronClientHooks;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import io.github.mnaputra.craftron.network.VideotronStreamServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * What all panels of a Videotron have in common: they merge with matching neighbors into one screen, react to redstone,
 * and pass clicks on to the page or open the Remote Control.
 */
public abstract class AbstractLedPanelBlock extends BaseEntityBlock {

    protected AbstractLedPanelBlock(Properties properties) {
        super(properties);
    }

    /**
     * Whether the player looks at the glowing side of the panel, as opposed to its casing.
     *
     * @param controller controller of the screen the panel belongs to
     */
    public abstract boolean isFrontHit(BlockState state, LedPanelBlockEntity controller, Player player, BlockHitResult hit);

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LedPanelBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && !oldState.is(state.getBlock())) {
            LedPanelMultiblockManager.rebuildAround(level, pos, null, state);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        VideotronStreamServer.onScreenBroken(level, pos);
        LedPanelMultiblockManager.rebuildAround(level, pos, state, null);
    }

    @Override
    protected void neighborChanged(
            BlockState state,
            Level level,
            BlockPos pos,
            Block block,
            @Nullable Orientation orientation,
            boolean movedByPiston
    ) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston);
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof LedPanelBlockEntity panel) {
            panel.resolveController().requestRedstoneUpdate();
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof LedPanelBlockEntity panel) {
            panel.resolveController().updateRedstone();
        }
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack itemStack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hitResult
    ) {
        // Holding Videotron Remote: open Remote Control GUI (or Keyboard Mode when sneaking)
        if (itemStack.getItem() instanceof VideotronRemoteItem) {
            if (level.isClientSide()) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof LedPanelBlockEntity panel) {
                    if (player.isShiftKeyDown()) {
                        CraftronClientHooks.openKeyboardScreen(panel.getControllerPos());
                    } else {
                        CraftronClientHooks.openVideotronScreen(panel.getControllerPos());
                    }
                }
            }
            return InteractionResult.SUCCESS;
        }

        // Holding any BlockItem (e.g. placing adjacent LED panels): let vanilla place the block
        if (itemStack.getItem() instanceof BlockItem) {
            return InteractionResult.PASS;
        }

        return InteractionResult.TRY_WITH_EMPTY_HAND;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        if (level.isClientSide()) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof LedPanelBlockEntity panel) {
                if (!player.isShiftKeyDown() && isFrontHit(state, panel.resolveController(), player, hitResult)) {
                    CraftronClientHooks.clickVideotronSurface(panel.getControllerPos(), hitResult.getLocation());
                } else {
                    CraftronClientHooks.openVideotronScreen(panel.getControllerPos());
                }
            }
        }
        return InteractionResult.SUCCESS;
    }
}

package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.client.CraftronClientHooks;
import io.github.mnaputra.craftron.item.VideotronRemoteItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Modular LED Videotron panel block.
 * Can be placed on walls (N/S/E/W), floors (UP), or ceilings (DOWN) and automatically merges
 * with adjacent coplanar panels facing the same direction into a single Chromium display.
 */
public class LedPanelBlock extends BaseEntityBlock {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;

    public LedPanelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getNearestLookingDirection().getOpposite();
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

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
            LedPanelMultiblockManager.rebuildAround(level, pos, state.getValue(FACING), false);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        LedPanelMultiblockManager.rebuildAround(level, pos, state.getValue(FACING), true);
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
                boolean hitFrontFace = hitResult.getDirection() == state.getValue(FACING);
                if (!player.isShiftKeyDown() && hitFrontFace) {
                    CraftronClientHooks.clickVideotronSurface(panel.getControllerPos(), hitResult.getLocation());
                } else {
                    CraftronClientHooks.openVideotronScreen(panel.getControllerPos());
                }
            }
        }
        return InteractionResult.SUCCESS;
    }
}

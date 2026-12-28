package io.github.mnaputra.craftron.item;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.CraftronClientHooks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Handheld remote controller for configuring and typing into any Craftron Videotron,
 * working both up close and from up to 24 blocks away.
 */
public class VideotronRemoteItem extends Item {
    private static final double REMOTE_REACH_BLOCKS = 24.0;

    public VideotronRemoteItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockEntity be = level.getBlockEntity(context.getClickedPos());
        if (be instanceof LedPanelBlockEntity panel) {
            if (level.isClientSide()) {
                if (context.getPlayer() != null && context.getPlayer().isShiftKeyDown()) {
                    CraftronClientHooks.openKeyboardScreen(panel.getControllerPos());
                } else {
                    CraftronClientHooks.openVideotronScreen(panel.getControllerPos());
                }
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // Point-and-click remote reach up to 24 blocks away
        HitResult hit = player.pick(REMOTE_REACH_BLOCKS, 0.0f, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            BlockEntity be = level.getBlockEntity(blockHit.getBlockPos());
            if (be instanceof LedPanelBlockEntity panel) {
                if (level.isClientSide()) {
                    if (player.isShiftKeyDown()) {
                        CraftronClientHooks.openKeyboardScreen(panel.getControllerPos());
                    } else {
                        CraftronClientHooks.openVideotronScreen(panel.getControllerPos());
                    }
                }
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }
}

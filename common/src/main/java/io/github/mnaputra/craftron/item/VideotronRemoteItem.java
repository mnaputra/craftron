package io.github.mnaputra.craftron.item;

import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.client.CraftronClientHooks;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Handheld remote controller for configuring and typing into any Craftron Videotron.
 * <ul>
 *     <li>Right-click a Videotron panel: opens full Videotron Remote Control GUI.</li>
 *     <li>Shift + Right-click a Videotron panel: enters direct live Keyboard Input Mode.</li>
 *     <li>Scroll wheel while aiming at a Videotron with the Remote: scrolls the live webpage.</li>
 * </ul>
 */
public class VideotronRemoteItem extends Item {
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
}

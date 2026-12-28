package io.github.mnaputra.craftron.mixin;

import io.github.mnaputra.craftron.client.VideotronInteractionManager;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts mouse wheel scrolling when the player is aiming at a Craftron Videotron while
 * holding the Videotron Remote or sneaking, forwarding smooth scrolling to Chromium.
 */
@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler {

    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true)
    private void craftron$onScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (VideotronInteractionManager.getInstance().handleMouseScroll(vertical)) {
            ci.cancel();
        }
    }
}

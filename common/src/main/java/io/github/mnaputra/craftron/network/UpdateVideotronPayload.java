package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Client-to-server payload updating a Videotron controller's URL, resolution, power state, or reload trigger.
 */
public record UpdateVideotronPayload(
        BlockPos controllerPos,
        String url,
        int resolutionOrdinal,
        boolean powered,
        boolean triggerReload
) implements CustomPacketPayload {

    public static final Type<UpdateVideotronPayload> TYPE =
            new Type<>(CraftronConstants.id("update_videotron"));

    public static final StreamCodec<FriendlyByteBuf, UpdateVideotronPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, UpdateVideotronPayload::controllerPos,
                    ByteBufCodecs.stringUtf8(UrlSanitizer.MAX_URL_LENGTH), UpdateVideotronPayload::url,
                    ByteBufCodecs.VAR_INT, UpdateVideotronPayload::resolutionOrdinal,
                    ByteBufCodecs.BOOL, UpdateVideotronPayload::powered,
                    ByteBufCodecs.BOOL, UpdateVideotronPayload::triggerReload,
                    UpdateVideotronPayload::new
            );

    private static final double MAX_INTERACT_DISTANCE_SQ = 32.0 * 32.0;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(UpdateVideotronPayload payload, ServerPlayer player) {
        if (player == null) {
            return;
        }
        BlockPos pos = payload.controllerPos();
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_INTERACT_DISTANCE_SQ) {
            return;
        }
        if (!player.level().isLoaded(pos)) {
            return;
        }
        BlockEntity be = player.level().getBlockEntity(pos);
        if (be instanceof LedPanelBlockEntity panel) {
            LedPanelBlockEntity controller = panel.resolveController();
            if (controller != null) {
                controller.applyConfiguration(
                        UrlSanitizer.sanitize(payload.url()),
                        VideotronResolution.byOrdinal(payload.resolutionOrdinal()),
                        payload.powered(),
                        payload.triggerReload()
                );
            }
        }
    }
}

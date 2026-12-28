package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.block.LedPanelBlockEntity;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Client-to-server payload updating a Videotron controller's URL, resolution, brightness,
 * LED pixel grid style, power state, audio volume/mute, or reload trigger.
 */
public record UpdateVideotronPayload(
        BlockPos controllerPos,
        String url,
        int resolutionOrdinal,
        int brightnessOrdinal,
        int pixelStyleOrdinal,
        boolean powered,
        int volumePercent,
        boolean muted,
        boolean triggerReload
) implements CustomPacketPayload {

    public static final Type<UpdateVideotronPayload> TYPE =
            new Type<>(CraftronConstants.id("update_videotron"));

    public static final StreamCodec<FriendlyByteBuf, UpdateVideotronPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeBlockPos(payload.controllerPos());
                        buf.writeUtf(payload.url(), UrlSanitizer.MAX_URL_LENGTH);
                        buf.writeVarInt(payload.resolutionOrdinal());
                        buf.writeVarInt(payload.brightnessOrdinal());
                        buf.writeVarInt(payload.pixelStyleOrdinal());
                        buf.writeBoolean(payload.powered());
                        buf.writeVarInt(payload.volumePercent());
                        buf.writeBoolean(payload.muted());
                        buf.writeBoolean(payload.triggerReload());
                    },
                    buf -> new UpdateVideotronPayload(
                            buf.readBlockPos(),
                            buf.readUtf(UrlSanitizer.MAX_URL_LENGTH),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean()
                    )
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
                        VideotronBrightness.byOrdinal(payload.brightnessOrdinal()),
                        LedPixelStyle.byOrdinal(payload.pixelStyleOrdinal()),
                        payload.powered(),
                        payload.volumePercent(),
                        payload.muted(),
                        payload.triggerReload()
                );
            }
        }
    }
}

package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: settings applied in the Remote GUI.
 *
 * @param url new address, or empty to stay on the current page. Sending the current one instead would undo the
 *            navigation of another player made while the GUI was open.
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
        int redstoneModeOrdinal,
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
                        buf.writeVarInt(payload.redstoneModeOrdinal());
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
                            buf.readVarInt(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

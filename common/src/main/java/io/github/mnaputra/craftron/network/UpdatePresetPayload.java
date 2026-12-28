package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: changes the page of one redstone preset.
 *
 * @param number preset number, from 1 to 15
 * @param url    new address, empty to clear the preset
 */
public record UpdatePresetPayload(BlockPos controllerPos, int number, String url) implements CustomPacketPayload {
    public static final Type<UpdatePresetPayload> TYPE = new Type<>(CraftronConstants.id("update_preset"));

    public static final StreamCodec<FriendlyByteBuf, UpdatePresetPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.number());
                buf.writeUtf(payload.url(), UrlSanitizer.MAX_URL_LENGTH);
            },
            buf -> new UpdatePresetPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readUtf(UrlSanitizer.MAX_URL_LENGTH)
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

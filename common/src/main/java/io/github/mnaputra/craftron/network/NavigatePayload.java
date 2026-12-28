package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: the browser of a player looking at a screen went to another page.
 *
 * @param baseRevision page revision the player was looking at
 * @param byPlayer     whether the player caused it, rather than the page on its own
 */
public record NavigatePayload(
        BlockPos controllerPos,
        int baseRevision,
        String url,
        boolean byPlayer
) implements CustomPacketPayload {
    public static final Type<NavigatePayload> TYPE = new Type<>(CraftronConstants.id("navigate"));

    public static final StreamCodec<FriendlyByteBuf, NavigatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.baseRevision());
                buf.writeUtf(payload.url(), UrlSanitizer.MAX_URL_LENGTH);
                buf.writeBoolean(payload.byPlayer());
            },
            buf -> new NavigatePayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readUtf(UrlSanitizer.MAX_URL_LENGTH),
                    buf.readBoolean()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

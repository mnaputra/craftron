package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Server-to-client: the page a screen shows now.
 *
 * @param author   player whose browser is already there, or {@code null}
 * @param rejected whether the receiver went somewhere it may not go and has to return
 */
public record SyncPagePayload(
        BlockPos controllerPos,
        int revision,
        String url,
        UUID author,
        boolean rejected
) implements CustomPacketPayload {
    public static final Type<SyncPagePayload> TYPE = new Type<>(CraftronConstants.id("sync_page"));

    public static final StreamCodec<FriendlyByteBuf, SyncPagePayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.revision());
                buf.writeUtf(payload.url(), UrlSanitizer.MAX_URL_LENGTH);
                buf.writeNullable(payload.author(), UUIDUtil.STREAM_CODEC);
                buf.writeBoolean(payload.rejected());
            },
            buf -> new SyncPagePayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readUtf(UrlSanitizer.MAX_URL_LENGTH),
                    buf.readNullable(UUIDUtil.STREAM_CODEC),
                    buf.readBoolean()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

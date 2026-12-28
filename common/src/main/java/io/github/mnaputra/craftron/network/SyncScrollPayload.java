package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client: scroll position of a screen.
 */
public record SyncScrollPayload(BlockPos controllerPos, int revision, int x, int y) implements CustomPacketPayload {
    public static final Type<SyncScrollPayload> TYPE = new Type<>(CraftronConstants.id("sync_scroll"));

    public static final StreamCodec<FriendlyByteBuf, SyncScrollPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.revision());
                buf.writeVarInt(payload.x());
                buf.writeVarInt(payload.y());
            },
            buf -> new SyncScrollPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

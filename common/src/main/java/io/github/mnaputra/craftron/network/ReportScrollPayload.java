package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: a player scrolled a screen.
 */
public record ReportScrollPayload(BlockPos controllerPos, int revision, int x, int y) implements CustomPacketPayload {
    public static final Type<ReportScrollPayload> TYPE = new Type<>(CraftronConstants.id("report_scroll"));

    public static final StreamCodec<FriendlyByteBuf, ReportScrollPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.revision());
                buf.writeVarInt(payload.x());
                buf.writeVarInt(payload.y());
            },
            buf -> new ReportScrollPayload(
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

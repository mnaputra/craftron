package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-host clientbound payload delivering a validated viewer input into the Mode B host browser.
 */
public record HostRelayInputPayload(
        BlockPos controllerPos,
        int hostEpoch,
        RelayInputPayload.Kind kind,
        int x,
        int y,
        int param1,
        int param2,
        String actorName
) implements CustomPacketPayload {
    public static final Type<HostRelayInputPayload> TYPE = new Type<>(CraftronConstants.id("host_relay_input"));

    public static final StreamCodec<FriendlyByteBuf, HostRelayInputPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.controllerPos());
                buf.writeVarInt(p.hostEpoch());
                buf.writeVarInt(p.kind().ordinal());
                buf.writeVarInt(p.x());
                buf.writeVarInt(p.y());
                buf.writeVarInt(p.param1());
                buf.writeVarInt(p.param2());
                buf.writeUtf(p.actorName() == null ? "" : p.actorName(), 64);
            },
            buf -> new HostRelayInputPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    RelayInputPayload.Kind.byOrdinal(buf.readVarInt()),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readUtf(64)
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

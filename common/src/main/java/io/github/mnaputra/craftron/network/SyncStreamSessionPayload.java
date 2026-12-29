package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.stream.StreamQuality;
import io.github.mnaputra.craftron.stream.SyncMode;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Server-to-client: authoritative Mode B streaming session assignment for a Videotron controller.
 */
public record SyncStreamSessionPayload(
        BlockPos controllerPos,
        SyncMode mode,
        UUID hostUuid,
        String hostName,
        int hostEpoch,
        int relayPort,
        String publicHostHint,
        String sessionToken,
        StreamQuality quality,
        int maxBitrateKbps,
        String controlOwnerName,
        String noticeKey
) implements CustomPacketPayload {
    public static final Type<SyncStreamSessionPayload> TYPE =
            new Type<>(CraftronConstants.id("sync_stream_session"));

    public static final StreamCodec<FriendlyByteBuf, SyncStreamSessionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.controllerPos());
                buf.writeVarInt(p.mode().ordinal());
                buf.writeBoolean(p.hostUuid() != null);
                if (p.hostUuid() != null) {
                    buf.writeUUID(p.hostUuid());
                }
                buf.writeUtf(p.hostName() == null ? "" : p.hostName(), 64);
                buf.writeVarInt(p.hostEpoch());
                buf.writeVarInt(p.relayPort());
                buf.writeUtf(p.publicHostHint() == null ? "" : p.publicHostHint(), 255);
                buf.writeUtf(p.sessionToken() == null ? "" : p.sessionToken(), 128);
                buf.writeVarInt(p.quality().ordinal());
                buf.writeVarInt(p.maxBitrateKbps());
                buf.writeUtf(p.controlOwnerName() == null ? "" : p.controlOwnerName(), 64);
                buf.writeUtf(p.noticeKey() == null ? "" : p.noticeKey(), 128);
            },
            buf -> new SyncStreamSessionPayload(
                    buf.readBlockPos(),
                    SyncMode.byOrdinal(buf.readVarInt()),
                    buf.readBoolean() ? buf.readUUID() : null,
                    buf.readUtf(64),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readUtf(255),
                    buf.readUtf(128),
                    StreamQuality.byOrdinal(buf.readVarInt()),
                    buf.readVarInt(),
                    buf.readUtf(64),
                    buf.readUtf(128)
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

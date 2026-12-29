package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Server-to-client: playback state of a screen.
 *
 * @param timeSeconds position at the moment of sending
 * @param leader      player whose browser the state comes from, or {@code null}
 */
public record SyncPlaybackPayload(
        BlockPos controllerPos,
        int revision,
        boolean playing,
        double timeSeconds,
        float rate,
        UUID leader
) implements CustomPacketPayload {
    public static final Type<SyncPlaybackPayload> TYPE = new Type<>(CraftronConstants.id("sync_playback"));

    public static final StreamCodec<FriendlyByteBuf, SyncPlaybackPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.revision());
                buf.writeBoolean(payload.playing());
                buf.writeDouble(payload.timeSeconds());
                buf.writeFloat(payload.rate());
                buf.writeNullable(payload.leader(), UUIDUtil.STREAM_CODEC);
            },
            buf -> new SyncPlaybackPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readNullable(UUIDUtil.STREAM_CODEC)
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

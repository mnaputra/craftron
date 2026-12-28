package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.sync.PlaybackReport;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: playback state of the main media in one player's browser.
 */
public record ReportPlaybackPayload(BlockPos controllerPos, PlaybackReport report) implements CustomPacketPayload {
    public static final Type<ReportPlaybackPayload> TYPE = new Type<>(CraftronConstants.id("report_playback"));

    public static final StreamCodec<FriendlyByteBuf, ReportPlaybackPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.controllerPos());
                buf.writeVarInt(payload.report().revision());
                buf.writeVarInt(payload.report().kind().ordinal());
                buf.writeBoolean(payload.report().playing());
                buf.writeDouble(payload.report().timeSeconds());
                buf.writeFloat((float) payload.report().rate());
            },
            buf -> new ReportPlaybackPayload(
                    buf.readBlockPos(),
                    new PlaybackReport(
                            buf.readVarInt(),
                            PlaybackReport.Kind.byOrdinal(buf.readVarInt()),
                            buf.readBoolean(),
                            buf.readDouble(),
                            buf.readFloat()
                    )
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

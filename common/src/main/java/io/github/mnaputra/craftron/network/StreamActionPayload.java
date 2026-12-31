package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server: Mode B lifecycle control actions (enable/disable, take/yield host, heartbeat, step-down).
 */
public record StreamActionPayload(
        BlockPos controllerPos,
        Action action,
        int hostEpoch
) implements CustomPacketPayload {
    public enum Action {
        ENABLE_MODE_B,
        DISABLE_MODE_B,
        TAKE_HOST,
        YIELD_HOST,
        HOST_HEARTBEAT,
        HOST_STEP_DOWN,
        REQUEST_STATE,
        SET_QUALITY;

        public static Action byOrdinal(int ordinal) {
            Action[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : REQUEST_STATE;
        }
    }

    public static final Type<StreamActionPayload> TYPE = new Type<>(CraftronConstants.id("stream_action"));

    public static final StreamCodec<FriendlyByteBuf, StreamActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.controllerPos());
                buf.writeVarInt(p.action().ordinal());
                buf.writeVarInt(p.hostEpoch());
            },
            buf -> new StreamActionPayload(
                    buf.readBlockPos(),
                    Action.byOrdinal(buf.readVarInt()),
                    buf.readVarInt()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

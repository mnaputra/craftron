package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Raw pointer/wheel/keyboard input relay used EXCLUSIVELY in Mode B (where a single isolated host browser exists).
 * Sent C2S by authorized viewers, validated &amp; throttled by the server, and forwarded S2C to the active host.
 */
public record RelayInputPayload(
        BlockPos controllerPos,
        int hostEpoch,
        Kind kind,
        int x,
        int y,
        int param1,
        int param2,
        String actorName
) implements CustomPacketPayload {
    public enum Kind {
        MOUSE_MOVE,
        MOUSE_DOWN,
        MOUSE_UP,
        MOUSE_WHEEL,
        KEY_DOWN,
        KEY_UP,
        CHAR_TYPED,
        NAV_BACK,
        NAV_FORWARD;

        public static Kind byOrdinal(int ordinal) {
            Kind[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : MOUSE_MOVE;
        }
    }

    public static final Type<RelayInputPayload> TYPE = new Type<>(CraftronConstants.id("relay_input"));

    public static final StreamCodec<FriendlyByteBuf, RelayInputPayload> STREAM_CODEC = StreamCodec.of(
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
            buf -> new RelayInputPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    Kind.byOrdinal(buf.readVarInt()),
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

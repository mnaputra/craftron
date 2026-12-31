package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.client.CraftronClientHooks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every payload of the mod, for the loaders to register. Handlers run on the main thread of the receiving side.
 */
public final class CraftronNetwork {
    /** Must change whenever a payload does, so that mismatched clients and servers do not connect. */
    public static final String PROTOCOL_VERSION = "7";

    public record Serverbound<T extends CustomPacketPayload>(
            Type<T> type, StreamCodec<FriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {}

    public record Clientbound<T extends CustomPacketPayload>(
            Type<T> type, StreamCodec<FriendlyByteBuf, T> codec, Consumer<T> handler) {}

    public static final List<Serverbound<?>> SERVERBOUND = List.of(
            new Serverbound<>(UpdateVideotronPayload.TYPE, UpdateVideotronPayload.STREAM_CODEC, VideotronServer::handleUpdate),
            new Serverbound<>(UpdatePresetPayload.TYPE, UpdatePresetPayload.STREAM_CODEC, VideotronServer::handlePreset),
            new Serverbound<>(NavigatePayload.TYPE, NavigatePayload.STREAM_CODEC, VideotronServer::handleNavigate),
            new Serverbound<>(ReportPlaybackPayload.TYPE, ReportPlaybackPayload.STREAM_CODEC, VideotronServer::handlePlayback),
            new Serverbound<>(ReportScrollPayload.TYPE, ReportScrollPayload.STREAM_CODEC, VideotronServer::handleScroll),
            new Serverbound<>(StreamActionPayload.TYPE, StreamActionPayload.STREAM_CODEC, VideotronStreamServer::handleStreamAction),
            new Serverbound<>(RelayInputPayload.TYPE, RelayInputPayload.STREAM_CODEC, VideotronStreamServer::handleRelayInput)
    );

    public static final List<Clientbound<?>> CLIENTBOUND = List.of(
            new Clientbound<>(SyncPagePayload.TYPE, SyncPagePayload.STREAM_CODEC, CraftronClientHooks::receive),
            new Clientbound<>(SyncPlaybackPayload.TYPE, SyncPlaybackPayload.STREAM_CODEC, CraftronClientHooks::receive),
            new Clientbound<>(SyncScrollPayload.TYPE, SyncScrollPayload.STREAM_CODEC, CraftronClientHooks::receive),
            new Clientbound<>(SyncRulesPayload.TYPE, SyncRulesPayload.STREAM_CODEC, CraftronClientHooks::receive),
            new Clientbound<>(SyncStreamSessionPayload.TYPE, SyncStreamSessionPayload.STREAM_CODEC, CraftronClientHooks::receive),
            new Clientbound<>(HostRelayInputPayload.TYPE, HostRelayInputPayload.STREAM_CODEC, CraftronClientHooks::receive)
    );

    private CraftronNetwork() {}
}

package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.config.NavigationRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-client on joining: the addresses screens may open here.
 */
public record SyncRulesPayload(
        NavigationRules rules,
        boolean allowModeBStreaming,
        boolean allowModeBRemoteInput
) implements CustomPacketPayload {
    public SyncRulesPayload(NavigationRules rules) {
        this(rules, false, true);
    }

    public static final Type<SyncRulesPayload> TYPE = new Type<>(CraftronConstants.id("sync_rules"));

    /** Keeps the packet below Minecraft's limit of 1 MiB. */
    private static final int MAX_DOMAINS = 2_000;
    private static final int MAX_DOMAIN_LENGTH = 255;

    public static final StreamCodec<FriendlyByteBuf, SyncRulesPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBoolean(payload.rules().blockPrivateNetworks());
                writeDomains(buf, payload.rules().domainAllowlist());
                writeDomains(buf, payload.rules().domainBlocklist());
                buf.writeBoolean(payload.allowModeBStreaming());
                buf.writeBoolean(payload.allowModeBRemoteInput());
            },
            buf -> new SyncRulesPayload(
                    new NavigationRules(buf.readBoolean(), readDomains(buf), readDomains(buf)),
                    buf.readBoolean(),
                    buf.readBoolean()
            )
    );

    private static void writeDomains(FriendlyByteBuf buf, List<String> domains) {
        List<String> sent = domains.stream().filter(d -> d.length() <= MAX_DOMAIN_LENGTH).limit(MAX_DOMAINS).toList();
        buf.writeVarInt(sent.size());
        sent.forEach(domain -> buf.writeUtf(domain, MAX_DOMAIN_LENGTH));
    }

    private static List<String> readDomains(FriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), MAX_DOMAINS);
        List<String> domains = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            domains.add(buf.readUtf(MAX_DOMAIN_LENGTH));
        }
        return domains;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

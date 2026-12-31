package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.config.NavigationRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-client on joining: the addresses screens may open here, Mode B stream flags, media signage & cinema config.
 */
public record SyncRulesPayload(
        NavigationRules rules,
        boolean allowModeBStreaming,
        boolean allowModeBRemoteInput,
        boolean enableMediaSignage,
        int mediaHttpPort,
        String mediaPublicBaseUrl,
        int maxMediaFileMb,
        boolean enableCinemaPlayer
) implements CustomPacketPayload {
    public SyncRulesPayload(NavigationRules rules) {
        this(rules, false, true);
    }

    public SyncRulesPayload(NavigationRules rules, boolean allowModeBStreaming, boolean allowModeBRemoteInput) {
        this(
                rules,
                allowModeBStreaming,
                allowModeBRemoteInput,
                CraftronServerConfig.MediaConfig.DEFAULTS.enableMediaSignage(),
                CraftronServerConfig.MediaConfig.DEFAULT_HTTP_PORT,
                CraftronServerConfig.MediaConfig.DEFAULTS.mediaPublicBaseUrl(),
                CraftronServerConfig.MediaConfig.DEFAULT_MAX_FILE_MB,
                CraftronServerConfig.MediaConfig.DEFAULTS.enableCinemaPlayer()
        );
    }

    public SyncRulesPayload(
            NavigationRules rules,
            boolean allowModeBStreaming,
            boolean allowModeBRemoteInput,
            boolean enableMediaSignage,
            int mediaHttpPort,
            String mediaPublicBaseUrl,
            int maxMediaFileMb
    ) {
        this(
                rules,
                allowModeBStreaming,
                allowModeBRemoteInput,
                enableMediaSignage,
                mediaHttpPort,
                mediaPublicBaseUrl,
                maxMediaFileMb,
                CraftronServerConfig.MediaConfig.DEFAULTS.enableCinemaPlayer()
        );
    }

    public static final Type<SyncRulesPayload> TYPE = new Type<>(CraftronConstants.id("sync_rules"));

    /** Keeps the packet below Minecraft's limit of 1 MiB. */
    private static final int MAX_DOMAINS = 2_000;
    private static final int MAX_DOMAIN_LENGTH = 255;
    private static final int MAX_BASE_URL_LENGTH = 512;

    public static final StreamCodec<FriendlyByteBuf, SyncRulesPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBoolean(payload.rules().blockPrivateNetworks());
                writeDomains(buf, payload.rules().domainAllowlist());
                writeDomains(buf, payload.rules().domainBlocklist());
                buf.writeBoolean(payload.allowModeBStreaming());
                buf.writeBoolean(payload.allowModeBRemoteInput());
                buf.writeBoolean(payload.enableMediaSignage());
                buf.writeVarInt(payload.mediaHttpPort());
                buf.writeUtf(payload.mediaPublicBaseUrl() == null ? "" : payload.mediaPublicBaseUrl(), MAX_BASE_URL_LENGTH);
                buf.writeVarInt(payload.maxMediaFileMb());
                buf.writeBoolean(payload.enableCinemaPlayer());
            },
            buf -> new SyncRulesPayload(
                    new NavigationRules(buf.readBoolean(), readDomains(buf), readDomains(buf)),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readUtf(MAX_BASE_URL_LENGTH),
                    buf.readVarInt(),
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

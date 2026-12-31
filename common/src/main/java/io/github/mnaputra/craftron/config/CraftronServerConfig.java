package io.github.mnaputra.craftron.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.platform.CraftronServices;
import io.github.mnaputra.craftron.videotron.MultiblockSolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Rules of a server (or of the host of a singleplayer or LAN world) read from {@code config/craftron-server.json},
 * created with defaults on first start. Changes take effect after a restart.
 *
 * @param maxScreenWidth        maximum width of one screen in blocks; larger walls become several screens
 * @param maxScreenHeight       maximum height of one screen in blocks
 * @param requireOpToEditUrl    whether only operators may change what a screen shows
 * @param allowGuestInteraction whether players who are not operators may control screens at all
 * @param navigation            addresses screens may open
 */
public record CraftronServerConfig(
        int maxScreenWidth,
        int maxScreenHeight,
        boolean requireOpToEditUrl,
        boolean allowGuestInteraction,
        NavigationRules navigation,
        StreamConfig stream,
        MediaConfig media
) {
    public record MediaConfig(
            boolean enableMediaSignage,
            int mediaHttpPort,
            String mediaPublicBaseUrl,
            int maxMediaFileMb,
            int maxTotalMediaMb,
            boolean requireOpToUploadMedia,
            String mediaAdminToken,
            boolean enableCinemaPlayer
    ) {
        public static final int DEFAULT_HTTP_PORT = 25576;
        public static final int DEFAULT_MAX_FILE_MB = 64;
        public static final int DEFAULT_MAX_TOTAL_MB = 1024;

        public static final MediaConfig DEFAULTS = new MediaConfig(
                true, DEFAULT_HTTP_PORT, "", DEFAULT_MAX_FILE_MB, DEFAULT_MAX_TOTAL_MB, true, "", true);

        public MediaConfig(
                boolean enableMediaSignage,
                int mediaHttpPort,
                String mediaPublicBaseUrl,
                int maxMediaFileMb,
                int maxTotalMediaMb,
                boolean requireOpToUploadMedia,
                String mediaAdminToken
        ) {
            this(enableMediaSignage, mediaHttpPort, mediaPublicBaseUrl, maxMediaFileMb, maxTotalMediaMb,
                    requireOpToUploadMedia, mediaAdminToken, true);
        }

        public MediaConfig {
            mediaHttpPort = Math.clamp(mediaHttpPort, 1024, 65535);
            String base = mediaPublicBaseUrl == null ? "" : mediaPublicBaseUrl.trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            mediaPublicBaseUrl = base;
            maxMediaFileMb = Math.clamp(maxMediaFileMb, 1, 512);
            maxTotalMediaMb = Math.clamp(Math.max(maxTotalMediaMb, maxMediaFileMb), 64, 16384);
            mediaAdminToken = mediaAdminToken == null ? "" : mediaAdminToken.trim();
        }
    }

    public record StreamConfig(
            boolean allowModeBStreaming,
            int streamRelayPort,
            String streamPublicHost,
            int maxStreamBitrateKbps,
            int maxHostedScreens,
            boolean allowModeBRemoteInput,
            String defaultStreamQuality
    ) {
        public static final int DEFAULT_RELAY_PORT = 25575;
        public static final int DEFAULT_MAX_BITRATE_KBPS = 1800;
        public static final int DEFAULT_MAX_HOSTED_SCREENS = 4;
        public static final String DEFAULT_STREAM_QUALITY = "480p30";

        public static final StreamConfig DEFAULTS = new StreamConfig(
                false, DEFAULT_RELAY_PORT, "", DEFAULT_MAX_BITRATE_KBPS, DEFAULT_MAX_HOSTED_SCREENS, true, DEFAULT_STREAM_QUALITY);

        public StreamConfig(
                boolean allowModeBStreaming,
                int streamRelayPort,
                String streamPublicHost,
                int maxStreamBitrateKbps,
                int maxHostedScreens,
                boolean allowModeBRemoteInput
        ) {
            this(allowModeBStreaming, streamRelayPort, streamPublicHost, maxStreamBitrateKbps, maxHostedScreens,
                    allowModeBRemoteInput, DEFAULT_STREAM_QUALITY);
        }

        public StreamConfig {
            streamRelayPort = Math.clamp(streamRelayPort, 1024, 65535);
            streamPublicHost = streamPublicHost == null ? "" : streamPublicHost.trim();
            maxStreamBitrateKbps = Math.clamp(maxStreamBitrateKbps, 300, 8000);
            maxHostedScreens = Math.clamp(maxHostedScreens, 1, 32);
            defaultStreamQuality = io.github.mnaputra.craftron.stream.StreamQuality
                    .parse(defaultStreamQuality, io.github.mnaputra.craftron.stream.StreamQuality.SD_480P30).label();
        }
    }

    public static final CraftronServerConfig DEFAULTS = new CraftronServerConfig(
            MultiblockSolver.MAX_WIDTH, MultiblockSolver.MAX_HEIGHT, false, true,
            NavigationRules.DEFAULTS, StreamConfig.DEFAULTS, MediaConfig.DEFAULTS);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String KEY_MAX_SCREEN_WIDTH = "maxScreenWidth";
    private static final String KEY_MAX_SCREEN_HEIGHT = "maxScreenHeight";
    private static final String KEY_REQUIRE_OP_TO_EDIT_URL = "requireOpToEditUrl";
    private static final String KEY_ALLOW_GUEST_INTERACTION = "allowGuestInteraction";
    private static final String KEY_BLOCK_PRIVATE_NETWORKS = "blockPrivateNetworks";
    private static final String KEY_DOMAIN_ALLOWLIST = "domainAllowlist";
    private static final String KEY_DOMAIN_BLOCKLIST = "domainBlocklist";
    private static final String KEY_ALLOW_MODE_B_STREAMING = "allowModeBStreaming";
    private static final String KEY_STREAM_RELAY_PORT = "streamRelayPort";
    private static final String KEY_STREAM_PUBLIC_HOST = "streamPublicHost";
    private static final String KEY_MAX_STREAM_BITRATE_KBPS = "maxStreamBitrateKbps";
    private static final String KEY_MAX_HOSTED_SCREENS = "maxHostedScreens";
    private static final String KEY_ALLOW_MODE_B_REMOTE_INPUT = "allowModeBRemoteInput";
    private static final String KEY_DEFAULT_STREAM_QUALITY = "defaultStreamQuality";
    private static final String KEY_ENABLE_MEDIA_SIGNAGE = "enableMediaSignage";
    private static final String KEY_MEDIA_HTTP_PORT = "mediaHttpPort";
    private static final String KEY_MEDIA_PUBLIC_BASE_URL = "mediaPublicBaseUrl";
    private static final String KEY_MAX_MEDIA_FILE_MB = "maxMediaFileMb";
    private static final String KEY_MAX_TOTAL_MEDIA_MB = "maxTotalMediaMb";
    private static final String KEY_REQUIRE_OP_TO_UPLOAD_MEDIA = "requireOpToUploadMedia";
    private static final String KEY_MEDIA_ADMIN_TOKEN = "mediaAdminToken";
    private static final String KEY_ENABLE_CINEMA_PLAYER = "enableCinemaPlayer";

    private static volatile CraftronServerConfig instance;

    public CraftronServerConfig(
            int maxScreenWidth,
            int maxScreenHeight,
            boolean requireOpToEditUrl,
            boolean allowGuestInteraction,
            NavigationRules navigation
    ) {
        this(maxScreenWidth, maxScreenHeight, requireOpToEditUrl, allowGuestInteraction, navigation,
                StreamConfig.DEFAULTS, MediaConfig.DEFAULTS);
    }

    public CraftronServerConfig(
            int maxScreenWidth,
            int maxScreenHeight,
            boolean requireOpToEditUrl,
            boolean allowGuestInteraction,
            NavigationRules navigation,
            StreamConfig stream
    ) {
        this(maxScreenWidth, maxScreenHeight, requireOpToEditUrl, allowGuestInteraction, navigation,
                stream, MediaConfig.DEFAULTS);
    }

    public CraftronServerConfig {
        maxScreenWidth = Math.clamp(maxScreenWidth, 1, MultiblockSolver.MAX_WIDTH);
        maxScreenHeight = Math.clamp(maxScreenHeight, 1, MultiblockSolver.MAX_HEIGHT);
        stream = stream == null ? StreamConfig.DEFAULTS : stream;
        media = media == null ? MediaConfig.DEFAULTS : media;
    }

    public static CraftronServerConfig get() {
        CraftronServerConfig config = instance;
        if (config == null) {
            config = reload();
        }
        return config;
    }

    public static CraftronServerConfig reload() {
        CraftronServerConfig config = load(CraftronServices.PLATFORM.getGameDirectory().resolve("config").resolve("craftron-server.json"));
        instance = config;
        return config;
    }

    public boolean mayControl(boolean operator) {
        return operator || allowGuestInteraction;
    }

    public boolean mayEditUrl(boolean operator) {
        return operator || allowGuestInteraction && !requireOpToEditUrl;
    }

    public static CraftronServerConfig load(Path file) {
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS.toJson());
                return DEFAULTS;
            }
            JsonObject json = GSON.fromJson(Files.readString(file), JsonObject.class);
            if (json == null) {
                throw new JsonParseException("The file is empty");
            }
            StreamConfig streamConfig = new StreamConfig(
                    booleanOr(json, KEY_ALLOW_MODE_B_STREAMING, StreamConfig.DEFAULTS.allowModeBStreaming()),
                    json.has(KEY_STREAM_RELAY_PORT) ? json.get(KEY_STREAM_RELAY_PORT).getAsInt() : StreamConfig.DEFAULT_RELAY_PORT,
                    json.has(KEY_STREAM_PUBLIC_HOST) ? json.get(KEY_STREAM_PUBLIC_HOST).getAsString() : "",
                    json.has(KEY_MAX_STREAM_BITRATE_KBPS) ? json.get(KEY_MAX_STREAM_BITRATE_KBPS).getAsInt() : StreamConfig.DEFAULT_MAX_BITRATE_KBPS,
                    json.has(KEY_MAX_HOSTED_SCREENS) ? json.get(KEY_MAX_HOSTED_SCREENS).getAsInt() : StreamConfig.DEFAULT_MAX_HOSTED_SCREENS,
                    booleanOr(json, KEY_ALLOW_MODE_B_REMOTE_INPUT, StreamConfig.DEFAULTS.allowModeBRemoteInput()),
                    json.has(KEY_DEFAULT_STREAM_QUALITY) ? json.get(KEY_DEFAULT_STREAM_QUALITY).getAsString() : StreamConfig.DEFAULT_STREAM_QUALITY
            );
            MediaConfig mediaConfig = new MediaConfig(
                    booleanOr(json, KEY_ENABLE_MEDIA_SIGNAGE, MediaConfig.DEFAULTS.enableMediaSignage()),
                    json.has(KEY_MEDIA_HTTP_PORT) ? json.get(KEY_MEDIA_HTTP_PORT).getAsInt() : MediaConfig.DEFAULT_HTTP_PORT,
                    json.has(KEY_MEDIA_PUBLIC_BASE_URL) ? json.get(KEY_MEDIA_PUBLIC_BASE_URL).getAsString() : "",
                    json.has(KEY_MAX_MEDIA_FILE_MB) ? json.get(KEY_MAX_MEDIA_FILE_MB).getAsInt() : MediaConfig.DEFAULT_MAX_FILE_MB,
                    json.has(KEY_MAX_TOTAL_MEDIA_MB) ? json.get(KEY_MAX_TOTAL_MEDIA_MB).getAsInt() : MediaConfig.DEFAULT_MAX_TOTAL_MB,
                    booleanOr(json, KEY_REQUIRE_OP_TO_UPLOAD_MEDIA, MediaConfig.DEFAULTS.requireOpToUploadMedia()),
                    json.has(KEY_MEDIA_ADMIN_TOKEN) ? json.get(KEY_MEDIA_ADMIN_TOKEN).getAsString() : "",
                    booleanOr(json, KEY_ENABLE_CINEMA_PLAYER, MediaConfig.DEFAULTS.enableCinemaPlayer())
            );
            CraftronServerConfig loaded = new CraftronServerConfig(
                    json.has(KEY_MAX_SCREEN_WIDTH) ? json.get(KEY_MAX_SCREEN_WIDTH).getAsInt() : DEFAULTS.maxScreenWidth,
                    json.has(KEY_MAX_SCREEN_HEIGHT) ? json.get(KEY_MAX_SCREEN_HEIGHT).getAsInt() : DEFAULTS.maxScreenHeight,
                    booleanOr(json, KEY_REQUIRE_OP_TO_EDIT_URL, DEFAULTS.requireOpToEditUrl),
                    booleanOr(json, KEY_ALLOW_GUEST_INTERACTION, DEFAULTS.allowGuestInteraction),
                    new NavigationRules(
                            booleanOr(json, KEY_BLOCK_PRIVATE_NETWORKS, DEFAULTS.navigation.blockPrivateNetworks()),
                            strings(json, KEY_DOMAIN_ALLOWLIST),
                            strings(json, KEY_DOMAIN_BLOCKLIST)
                    ),
                    streamConfig,
                    mediaConfig
            );
            addMissingSettings(file, json);
            return loaded;
        } catch (IOException | JsonParseException | UnsupportedOperationException | IllegalStateException
                 | ClassCastException | NumberFormatException e) {
            CraftronConstants.LOGGER.error(
                    "Could not read {}. None of its restrictions are active, using the default server rules", file, e);
            return DEFAULTS;
        }
    }

    /** Adds newly introduced default keys to older config files without touching existing user values. */
    private static void addMissingSettings(Path file, JsonObject json) {
        JsonObject defaultsJson = GSON.fromJson(DEFAULTS.toJson(), JsonObject.class);
        boolean changed = false;
        for (Map.Entry<String, JsonElement> entry : defaultsJson.entrySet()) {
            if (!json.has(entry.getKey())) {
                json.add(entry.getKey(), entry.getValue());
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        try {
            Files.writeString(file, GSON.toJson(json));
        } catch (IOException e) {
            CraftronConstants.LOGGER.warn("Could not add new settings to {}", file, e);
        }
    }

    /** Unlike {@code getAsBoolean()}, does not take a typo such as "yes" for {@code false}. */
    private static boolean booleanOr(JsonObject json, String key, boolean fallback) {
        if (!json.has(key)) {
            return fallback;
        }
        JsonElement value = json.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new JsonParseException(key + " must be true or false, not " + value);
        }
        return value.getAsBoolean();
    }

    private static List<String> strings(JsonObject json, String key) {
        List<String> values = new ArrayList<>();
        if (json.has(key)) {
            for (JsonElement element : json.getAsJsonArray(key)) {
                values.add(element.getAsString());
            }
        }
        return values;
    }

    private String toJson() {
        JsonObject json = new JsonObject();
        json.addProperty(KEY_MAX_SCREEN_WIDTH, maxScreenWidth);
        json.addProperty(KEY_MAX_SCREEN_HEIGHT, maxScreenHeight);
        json.addProperty(KEY_REQUIRE_OP_TO_EDIT_URL, requireOpToEditUrl);
        json.addProperty(KEY_ALLOW_GUEST_INTERACTION, allowGuestInteraction);
        json.addProperty(KEY_BLOCK_PRIVATE_NETWORKS, navigation.blockPrivateNetworks());
        json.add(KEY_DOMAIN_ALLOWLIST, array(navigation.domainAllowlist()));
        json.add(KEY_DOMAIN_BLOCKLIST, array(navigation.domainBlocklist()));
        json.addProperty(KEY_ALLOW_MODE_B_STREAMING, stream.allowModeBStreaming());
        json.addProperty(KEY_STREAM_RELAY_PORT, stream.streamRelayPort());
        json.addProperty(KEY_STREAM_PUBLIC_HOST, stream.streamPublicHost());
        json.addProperty(KEY_MAX_STREAM_BITRATE_KBPS, stream.maxStreamBitrateKbps());
        json.addProperty(KEY_MAX_HOSTED_SCREENS, stream.maxHostedScreens());
        json.addProperty(KEY_ALLOW_MODE_B_REMOTE_INPUT, stream.allowModeBRemoteInput());
        json.addProperty(KEY_DEFAULT_STREAM_QUALITY, stream.defaultStreamQuality());
        json.addProperty(KEY_ENABLE_MEDIA_SIGNAGE, media.enableMediaSignage());
        json.addProperty(KEY_MEDIA_HTTP_PORT, media.mediaHttpPort());
        json.addProperty(KEY_MEDIA_PUBLIC_BASE_URL, media.mediaPublicBaseUrl());
        json.addProperty(KEY_MAX_MEDIA_FILE_MB, media.maxMediaFileMb());
        json.addProperty(KEY_MAX_TOTAL_MEDIA_MB, media.maxTotalMediaMb());
        json.addProperty(KEY_REQUIRE_OP_TO_UPLOAD_MEDIA, media.requireOpToUploadMedia());
        json.addProperty(KEY_MEDIA_ADMIN_TOKEN, media.mediaAdminToken());
        json.addProperty(KEY_ENABLE_CINEMA_PLAYER, media.enableCinemaPlayer());
        return GSON.toJson(json);
    }

    private static JsonArray array(List<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }
}

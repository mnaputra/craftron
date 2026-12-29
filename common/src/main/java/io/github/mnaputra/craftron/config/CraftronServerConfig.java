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
        NavigationRules navigation
) {
    public static final CraftronServerConfig DEFAULTS = new CraftronServerConfig(
            MultiblockSolver.MAX_WIDTH, MultiblockSolver.MAX_HEIGHT, false, true, NavigationRules.DEFAULTS);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String KEY_MAX_SCREEN_WIDTH = "maxScreenWidth";
    private static final String KEY_MAX_SCREEN_HEIGHT = "maxScreenHeight";
    private static final String KEY_REQUIRE_OP_TO_EDIT_URL = "requireOpToEditUrl";
    private static final String KEY_ALLOW_GUEST_INTERACTION = "allowGuestInteraction";
    private static final String KEY_BLOCK_PRIVATE_NETWORKS = "blockPrivateNetworks";
    private static final String KEY_DOMAIN_ALLOWLIST = "domainAllowlist";
    private static final String KEY_DOMAIN_BLOCKLIST = "domainBlocklist";

    private static volatile CraftronServerConfig instance;

    public CraftronServerConfig {
        maxScreenWidth = Math.clamp(maxScreenWidth, 1, MultiblockSolver.MAX_WIDTH);
        maxScreenHeight = Math.clamp(maxScreenHeight, 1, MultiblockSolver.MAX_HEIGHT);
    }

    public static CraftronServerConfig get() {
        CraftronServerConfig config = instance;
        if (config == null) {
            config = load(CraftronServices.PLATFORM.getGameDirectory().resolve("config").resolve("craftron-server.json"));
            instance = config;
        }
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
            return new CraftronServerConfig(
                    json.has(KEY_MAX_SCREEN_WIDTH) ? json.get(KEY_MAX_SCREEN_WIDTH).getAsInt() : DEFAULTS.maxScreenWidth,
                    json.has(KEY_MAX_SCREEN_HEIGHT) ? json.get(KEY_MAX_SCREEN_HEIGHT).getAsInt() : DEFAULTS.maxScreenHeight,
                    booleanOr(json, KEY_REQUIRE_OP_TO_EDIT_URL, DEFAULTS.requireOpToEditUrl),
                    booleanOr(json, KEY_ALLOW_GUEST_INTERACTION, DEFAULTS.allowGuestInteraction),
                    new NavigationRules(
                            booleanOr(json, KEY_BLOCK_PRIVATE_NETWORKS, DEFAULTS.navigation.blockPrivateNetworks()),
                            strings(json, KEY_DOMAIN_ALLOWLIST),
                            strings(json, KEY_DOMAIN_BLOCKLIST)
                    )
            );
        } catch (IOException | JsonParseException | UnsupportedOperationException | IllegalStateException
                 | ClassCastException | NumberFormatException e) {
            CraftronConstants.LOGGER.error(
                    "Could not read {}. None of its restrictions are active, using the default server rules", file, e);
            return DEFAULTS;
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
        return GSON.toJson(json);
    }

    private static JsonArray array(List<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }
}

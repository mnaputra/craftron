package io.github.mnaputra.craftron.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.mnaputra.craftron.CraftronConstants;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client preferences read from {@code config/craftron-client.json}, created with defaults on first use.
 *
 * @param audioRadius       distance in blocks at which Videotron audio becomes silent
 * @param maxActiveBrowsers maximum number of simultaneously live Chromium instances
 */
public record CraftronClientConfig(int audioRadius, int maxActiveBrowsers) {
    public static final CraftronClientConfig DEFAULTS = new CraftronClientConfig(24, 8);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String KEY_AUDIO_RADIUS = "audioRadius";
    private static final String KEY_MAX_ACTIVE_BROWSERS = "maxActiveBrowsers";

    public CraftronClientConfig {
        audioRadius = Math.clamp(audioRadius, 4, 128);
        maxActiveBrowsers = Math.clamp(maxActiveBrowsers, 1, 32);
    }

    public static CraftronClientConfig load(Path file) {
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS.toJson());
                return DEFAULTS;
            }
            JsonObject json = GSON.fromJson(Files.readString(file), JsonObject.class);
            if (json == null) {
                return DEFAULTS;
            }
            return new CraftronClientConfig(
                    json.has(KEY_AUDIO_RADIUS) ? json.get(KEY_AUDIO_RADIUS).getAsInt() : DEFAULTS.audioRadius,
                    json.has(KEY_MAX_ACTIVE_BROWSERS) ? json.get(KEY_MAX_ACTIVE_BROWSERS).getAsInt() : DEFAULTS.maxActiveBrowsers
            );
        } catch (IOException | JsonParseException | UnsupportedOperationException | IllegalStateException
                 | NumberFormatException e) {
            CraftronConstants.LOGGER.warn("Could not read {}, using default client settings", file, e);
            return DEFAULTS;
        }
    }

    private String toJson() {
        JsonObject json = new JsonObject();
        json.addProperty(KEY_AUDIO_RADIUS, audioRadius);
        json.addProperty(KEY_MAX_ACTIVE_BROWSERS, maxActiveBrowsers);
        return GSON.toJson(json);
    }
}

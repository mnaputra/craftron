package io.github.mnaputra.craftron.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.BrowserConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client preferences read from {@code config/craftron-client.json}, created with defaults on first use.
 *
 * @param audioRadius         distance in blocks at which Videotron audio becomes silent
 * @param maxActiveBrowsers   maximum number of simultaneously live Chromium instances
 * @param maxRenderFps        frame rate cap of screens up to 1280x720
 * @param maxRenderFpsHighRes frame rate cap of screens with a higher resolution
 */
public record CraftronClientConfig(int audioRadius, int maxActiveBrowsers, int maxRenderFps, int maxRenderFpsHighRes) {
    public static final CraftronClientConfig DEFAULTS = new CraftronClientConfig(24, 8, 30, 24);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String KEY_AUDIO_RADIUS = "audioRadius";
    private static final String KEY_MAX_ACTIVE_BROWSERS = "maxActiveBrowsers";
    private static final String KEY_MAX_RENDER_FPS = "maxRenderFps";
    private static final String KEY_MAX_RENDER_FPS_HIGH_RES = "maxRenderFpsHighRes";

    public CraftronClientConfig {
        audioRadius = Math.clamp(audioRadius, 4, 128);
        maxActiveBrowsers = Math.clamp(maxActiveBrowsers, 1, 32);
        maxRenderFps = Math.clamp(maxRenderFps, BrowserConfig.MIN_FPS, BrowserConfig.DEFAULT_FPS);
        maxRenderFpsHighRes = Math.clamp(maxRenderFpsHighRes, BrowserConfig.MIN_FPS, BrowserConfig.DEFAULT_FPS);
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
                    intOr(json, KEY_AUDIO_RADIUS, DEFAULTS.audioRadius),
                    intOr(json, KEY_MAX_ACTIVE_BROWSERS, DEFAULTS.maxActiveBrowsers),
                    intOr(json, KEY_MAX_RENDER_FPS, DEFAULTS.maxRenderFps),
                    intOr(json, KEY_MAX_RENDER_FPS_HIGH_RES, DEFAULTS.maxRenderFpsHighRes)
            );
        } catch (IOException | JsonParseException | UnsupportedOperationException | IllegalStateException
                 | NumberFormatException e) {
            CraftronConstants.LOGGER.warn("Could not read {}, using default client settings", file, e);
            return DEFAULTS;
        }
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        return json.has(key) ? json.get(key).getAsInt() : fallback;
    }

    private String toJson() {
        JsonObject json = new JsonObject();
        json.addProperty(KEY_AUDIO_RADIUS, audioRadius);
        json.addProperty(KEY_MAX_ACTIVE_BROWSERS, maxActiveBrowsers);
        json.addProperty(KEY_MAX_RENDER_FPS, maxRenderFps);
        json.addProperty(KEY_MAX_RENDER_FPS_HIGH_RES, maxRenderFpsHighRes);
        return GSON.toJson(json);
    }
}

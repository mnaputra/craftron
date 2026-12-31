package io.github.mnaputra.craftron.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.BrowserConfig;
import io.github.mnaputra.craftron.videotron.VideotronResolution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Client preferences read from {@code config/craftron-client.json}, created with defaults on first use.
 *
 * @param audioRadius         distance in blocks at which Videotron audio becomes silent
 * @param maxActiveBrowsers   maximum number of simultaneously live Chromium instances
 * @param maxRenderFps        frame rate cap of screens up to 1280x720
 * @param maxRenderFpsHighRes frame rate cap of screens with a higher resolution
 * @param unfocusedRenderFps  frame rate cap of all screens while the player uses another window
 * @param resourceLogSeconds  time between two lines about resource usage in the log, 0 for none
 */
public record CraftronClientConfig(
        int audioRadius,
        int maxActiveBrowsers,
        int maxRenderFps,
        int maxRenderFpsHighRes,
        int unfocusedRenderFps,
        int resourceLogSeconds,
        int mediaCacheMaxMb,
        double cinemaDriftSeekThresholdSec
) {
    public static final int DEFAULT_MEDIA_CACHE_MAX_MB = 512;
    public static final double DEFAULT_CINEMA_DRIFT_SEEK_THRESHOLD_SEC = 1.5;
    public static final CraftronClientConfig DEFAULTS = new CraftronClientConfig(
            24, 8, 30, 24, 15, 0, DEFAULT_MEDIA_CACHE_MAX_MB, DEFAULT_CINEMA_DRIFT_SEEK_THRESHOLD_SEC);

    private static final int HIGH_RES_PIXELS = 1280 * 720;
    private static final int ULTRA_HIGH_RES_PIXELS = 1920 * 1080;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String KEY_AUDIO_RADIUS = "audioRadius";
    private static final String KEY_MAX_ACTIVE_BROWSERS = "maxActiveBrowsers";
    private static final String KEY_MAX_RENDER_FPS = "maxRenderFps";
    private static final String KEY_MAX_RENDER_FPS_HIGH_RES = "maxRenderFpsHighRes";
    private static final String KEY_UNFOCUSED_RENDER_FPS = "unfocusedRenderFps";
    private static final String KEY_RESOURCE_LOG_SECONDS = "resourceLogSeconds";
    private static final String KEY_MEDIA_CACHE_MAX_MB = "mediaCacheMaxMb";
    private static final String KEY_CINEMA_DRIFT_SEEK_THRESHOLD_SEC = "cinemaDriftSeekThresholdSec";

    public CraftronClientConfig(
            int audioRadius,
            int maxActiveBrowsers,
            int maxRenderFps,
            int maxRenderFpsHighRes,
            int unfocusedRenderFps,
            int resourceLogSeconds
    ) {
        this(audioRadius, maxActiveBrowsers, maxRenderFps, maxRenderFpsHighRes, unfocusedRenderFps,
                resourceLogSeconds, DEFAULT_MEDIA_CACHE_MAX_MB, DEFAULT_CINEMA_DRIFT_SEEK_THRESHOLD_SEC);
    }

    public CraftronClientConfig(
            int audioRadius,
            int maxActiveBrowsers,
            int maxRenderFps,
            int maxRenderFpsHighRes,
            int unfocusedRenderFps,
            int resourceLogSeconds,
            int mediaCacheMaxMb
    ) {
        this(audioRadius, maxActiveBrowsers, maxRenderFps, maxRenderFpsHighRes, unfocusedRenderFps,
                resourceLogSeconds, mediaCacheMaxMb, DEFAULT_CINEMA_DRIFT_SEEK_THRESHOLD_SEC);
    }

    public CraftronClientConfig {
        audioRadius = Math.clamp(audioRadius, 4, 128);
        maxActiveBrowsers = Math.clamp(maxActiveBrowsers, 1, 32);
        maxRenderFps = Math.clamp(maxRenderFps, BrowserConfig.MIN_FPS, BrowserConfig.DEFAULT_FPS);
        maxRenderFpsHighRes = Math.clamp(maxRenderFpsHighRes, BrowserConfig.MIN_FPS, BrowserConfig.DEFAULT_FPS);
        unfocusedRenderFps = Math.clamp(unfocusedRenderFps, BrowserConfig.MIN_FPS, BrowserConfig.DEFAULT_FPS);
        resourceLogSeconds = resourceLogSeconds <= 0 ? 0 : Math.clamp(resourceLogSeconds, 10, 3600);
        mediaCacheMaxMb = Math.clamp(mediaCacheMaxMb, 64, 8192);
        cinemaDriftSeekThresholdSec = Double.isFinite(cinemaDriftSeekThresholdSec)
                ? Math.clamp(cinemaDriftSeekThresholdSec, 0.5, 10.0)
                : DEFAULT_CINEMA_DRIFT_SEEK_THRESHOLD_SEC;
    }

    /**
     * Frame rate cap of a screen with the given resolution.
     */
    public int maxFps(VideotronResolution resolution, boolean windowFocused) {
        int cap = maxRenderFps;
        int pixels = resolution.width() * resolution.height();
        if (pixels > HIGH_RES_PIXELS) {
            cap = Math.min(cap, maxRenderFpsHighRes);
        }
        if (pixels > ULTRA_HIGH_RES_PIXELS) {
            cap = Math.min(cap, Math.min(maxRenderFpsHighRes, 20));
        }
        return windowFocused ? cap : Math.min(cap, unfocusedRenderFps);
    }

    public static CraftronClientConfig load(Path file) {
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(DEFAULTS.toJson()));
                return DEFAULTS;
            }
            JsonObject json = GSON.fromJson(Files.readString(file), JsonObject.class);
            if (json == null) {
                return DEFAULTS;
            }
            CraftronClientConfig config = new CraftronClientConfig(
                    intOr(json, KEY_AUDIO_RADIUS, DEFAULTS.audioRadius),
                    intOr(json, KEY_MAX_ACTIVE_BROWSERS, DEFAULTS.maxActiveBrowsers),
                    intOr(json, KEY_MAX_RENDER_FPS, DEFAULTS.maxRenderFps),
                    intOr(json, KEY_MAX_RENDER_FPS_HIGH_RES, DEFAULTS.maxRenderFpsHighRes),
                    intOr(json, KEY_UNFOCUSED_RENDER_FPS, DEFAULTS.unfocusedRenderFps),
                    intOr(json, KEY_RESOURCE_LOG_SECONDS, DEFAULTS.resourceLogSeconds),
                    intOr(json, KEY_MEDIA_CACHE_MAX_MB, DEFAULTS.mediaCacheMaxMb),
                    doubleOr(json, KEY_CINEMA_DRIFT_SEEK_THRESHOLD_SEC, DEFAULTS.cinemaDriftSeekThresholdSec)
            );
            addMissingSettings(file, json);
            return config;
        } catch (IOException | JsonParseException | UnsupportedOperationException | IllegalStateException
                 | NumberFormatException e) {
            CraftronConstants.LOGGER.warn("Could not read {}, using default client settings", file, e);
            return DEFAULTS;
        }
    }

    /**
     * Shows players who come from an older version which settings are new; everything they wrote stays.
     */
    private static void addMissingSettings(Path file, JsonObject json) {
        boolean changed = false;
        for (Map.Entry<String, JsonElement> setting : DEFAULTS.toJson().entrySet()) {
            if (!json.has(setting.getKey())) {
                json.add(setting.getKey(), setting.getValue());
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

    private static int intOr(JsonObject json, String key, int fallback) {
        return json.has(key) ? json.get(key).getAsInt() : fallback;
    }

    private static double doubleOr(JsonObject json, String key, double fallback) {
        return json.has(key) ? json.get(key).getAsDouble() : fallback;
    }

    private JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty(KEY_AUDIO_RADIUS, audioRadius);
        json.addProperty(KEY_MAX_ACTIVE_BROWSERS, maxActiveBrowsers);
        json.addProperty(KEY_MAX_RENDER_FPS, maxRenderFps);
        json.addProperty(KEY_MAX_RENDER_FPS_HIGH_RES, maxRenderFpsHighRes);
        json.addProperty(KEY_UNFOCUSED_RENDER_FPS, unfocusedRenderFps);
        json.addProperty(KEY_RESOURCE_LOG_SECONDS, resourceLogSeconds);
        json.addProperty(KEY_MEDIA_CACHE_MAX_MB, mediaCacheMaxMb);
        json.addProperty(KEY_CINEMA_DRIFT_SEEK_THRESHOLD_SEC, cinemaDriftSeekThresholdSec);
        return json;
    }
}

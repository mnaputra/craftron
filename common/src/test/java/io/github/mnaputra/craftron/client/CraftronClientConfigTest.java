package io.github.mnaputra.craftron.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static io.github.mnaputra.craftron.videotron.VideotronResolution.FHD_1920x1080;
import static io.github.mnaputra.craftron.videotron.VideotronResolution.HD_1280x720;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftronClientConfigTest {
    @TempDir
    Path dir;

    @Test
    void createsDefaultsThenReadsThemBack() {
        Path file = dir.resolve("config/craftron-client.json");
        assertEquals(new CraftronClientConfig(24, 8, 30, 24, 15, 0), CraftronClientConfig.load(file));
        assertEquals(new CraftronClientConfig(24, 8, 30, 24, 15, 0), CraftronClientConfig.load(file));
    }

    @Test
    void readsPartialFileAndClampsOutOfRangeValues() throws IOException {
        assertEquals(new CraftronClientConfig(48, 8, 30, 24, 15, 0), load("{\"audioRadius\": 48}"));
        assertEquals(new CraftronClientConfig(128, 1, 30, 24, 15, 0), load("{\"audioRadius\": 9999, \"maxActiveBrowsers\": 0}"));
        assertEquals(new CraftronClientConfig(24, 8, 5, 30, 5, 10),
                load("{\"maxRenderFps\": 0, \"maxRenderFpsHighRes\": 144, \"unfocusedRenderFps\": 1, \"resourceLogSeconds\": 1}"));
        assertEquals(0, load("{\"resourceLogSeconds\": -5}").resourceLogSeconds());
    }

    @Test
    void addsNewSettingsToAnOlderFileAndKeepsTheRest() throws IOException {
        load("{\"maxRenderFps\": 20, \"note\": \"mine\"}");
        String updated = Files.readString(dir.resolve("c.json"));
        assertTrue(updated.contains("\"note\": \"mine\""), updated);
        assertTrue(updated.contains("\"resourceLogSeconds\": 0"), updated);
        assertTrue(updated.contains("\"mediaCacheMaxMb\": 512"), updated);
        assertTrue(updated.contains("\"cinemaDriftSeekThresholdSec\": 1.5"), updated);
        assertEquals(new CraftronClientConfig(24, 8, 20, 24, 15, 0), CraftronClientConfig.load(dir.resolve("c.json")));
    }

    @Test
    void clampsMediaCacheMaxMb() throws IOException {
        assertEquals(512, CraftronClientConfig.DEFAULTS.mediaCacheMaxMb());
        assertEquals(64, load("{\"mediaCacheMaxMb\": 1}").mediaCacheMaxMb());
        assertEquals(8192, load("{\"mediaCacheMaxMb\": 99999}").mediaCacheMaxMb());
    }

    @Test
    void clampsCinemaDriftSeekThresholdSec() throws IOException {
        assertEquals(1.5, CraftronClientConfig.DEFAULTS.cinemaDriftSeekThresholdSec());
        assertEquals(0.5, load("{\"cinemaDriftSeekThresholdSec\": 0.1}").cinemaDriftSeekThresholdSec());
        assertEquals(10.0, load("{\"cinemaDriftSeekThresholdSec\": 99.0}").cinemaDriftSeekThresholdSec());
    }

    @Test
    void capsFrameRateByResolutionAndWindowFocus() {
        CraftronClientConfig config = new CraftronClientConfig(24, 8, 30, 24, 15, 0);
        assertEquals(30, config.maxFps(HD_1280x720, true));
        assertEquals(24, config.maxFps(FHD_1920x1080, true));
        assertEquals(15, config.maxFps(HD_1280x720, false));
        assertEquals(20, new CraftronClientConfig(24, 8, 20, 24, 15, 0).maxFps(FHD_1920x1080, true));
        assertEquals(10, new CraftronClientConfig(24, 8, 10, 24, 15, 0).maxFps(HD_1280x720, false));
    }

    @Test
    void fallsBackToDefaultsWithoutOverwritingBrokenFile() throws IOException {
        for (String broken : new String[]{"", "{oops", "[]", "{\"audioRadius\": \"loud\"}", "{\"audioRadius\": null}"}) {
            assertEquals(CraftronClientConfig.DEFAULTS, load(broken), broken);
            assertEquals(broken, Files.readString(dir.resolve("c.json")));
        }
    }

    private CraftronClientConfig load(String content) throws IOException {
        Path file = dir.resolve("c.json");
        Files.writeString(file, content);
        return CraftronClientConfig.load(file);
    }
}

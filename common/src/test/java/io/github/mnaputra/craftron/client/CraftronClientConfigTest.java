package io.github.mnaputra.craftron.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CraftronClientConfigTest {
    @TempDir
    Path dir;

    @Test
    void createsDefaultsThenReadsThemBack() {
        Path file = dir.resolve("config/craftron-client.json");
        assertEquals(new CraftronClientConfig(24, 8, 30, 24), CraftronClientConfig.load(file));
        assertEquals(new CraftronClientConfig(24, 8, 30, 24), CraftronClientConfig.load(file));
    }

    @Test
    void readsPartialFileAndClampsOutOfRangeValues() throws IOException {
        assertEquals(new CraftronClientConfig(48, 8, 30, 24), load("{\"audioRadius\": 48}"));
        assertEquals(new CraftronClientConfig(128, 1, 30, 24), load("{\"audioRadius\": 9999, \"maxActiveBrowsers\": 0}"));
        assertEquals(new CraftronClientConfig(24, 8, 5, 30),
                load("{\"maxRenderFps\": 0, \"maxRenderFpsHighRes\": 144}"));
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

package io.github.mnaputra.craftron.config;

import io.github.mnaputra.craftron.videotron.MultiblockSolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftronServerConfigTest {
    @TempDir
    Path directory;

    private CraftronServerConfig load(String json) throws IOException {
        Path file = directory.resolve("craftron-server.json");
        Files.writeString(file, json);
        return CraftronServerConfig.load(file);
    }

    @Test
    void missingFileIsCreatedWithDefaults() throws IOException {
        Path file = directory.resolve("config").resolve("craftron-server.json");
        assertEquals(CraftronServerConfig.DEFAULTS, CraftronServerConfig.load(file));
        String written = Files.readString(file);
        for (String key : List.of("maxScreenWidth", "maxScreenHeight", "requireOpToEditUrl", "allowGuestInteraction",
                "blockPrivateNetworks", "domainAllowlist", "domainBlocklist",
                "enableMediaSignage", "mediaHttpPort", "mediaPublicBaseUrl",
                "maxMediaFileMb", "maxTotalMediaMb", "requireOpToUploadMedia", "mediaAdminToken", "enableCinemaPlayer")) {
            assertTrue(written.contains("\"" + key + "\""), key);
        }
        assertEquals(CraftronServerConfig.DEFAULTS, CraftronServerConfig.load(file));
    }

    @Test
    void defaultsMatchTheSpecification() {
        CraftronServerConfig defaults = CraftronServerConfig.DEFAULTS;
        assertEquals(24, defaults.maxScreenWidth());
        assertEquals(16, defaults.maxScreenHeight());
        assertFalse(defaults.requireOpToEditUrl());
        assertTrue(defaults.allowGuestInteraction());
        assertTrue(defaults.navigation().blockPrivateNetworks());
        assertTrue(defaults.navigation().domainAllowlist().isEmpty());
        assertTrue(defaults.navigation().domainBlocklist().isEmpty());
    }

    @Test
    void readsEverySetting() throws IOException {
        CraftronServerConfig config = load("""
                {
                  "maxScreenWidth": 8, "maxScreenHeight": 5,
                  "requireOpToEditUrl": true, "allowGuestInteraction": false, "blockPrivateNetworks": false,
                  "domainAllowlist": ["youtube.com"], "domainBlocklist": ["bad.example"]
                }""");
        assertEquals(new CraftronServerConfig(8, 5, true, false,
                new NavigationRules(false, List.of("youtube.com"), List.of("bad.example"))), config);
    }

    @Test
    void absentKeysKeepTheirDefaults() throws IOException {
        CraftronServerConfig config = load("{\"requireOpToEditUrl\": true}");
        assertTrue(config.requireOpToEditUrl());
        assertEquals(24, config.maxScreenWidth());
        assertTrue(config.navigation().blockPrivateNetworks());
    }

    @Test
    void sizesAreClampedToWhatTheModSupports() throws IOException {
        CraftronServerConfig config = load("{\"maxScreenWidth\": 1000, \"maxScreenHeight\": 0}");
        assertEquals(MultiblockSolver.MAX_WIDTH, config.maxScreenWidth());
        assertEquals(1, config.maxScreenHeight());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "[]", "{\"maxScreenWidth\": \"wide\"}", "{\"blockPrivateNetworks\": \"yes\"}",
            "{\"domainBlocklist\": \"bad.example\"}", "{\"domainBlocklist\": [[]]}", "{\"maxScreenWidth\": null}"})
    void brokenFileFallsBackToDefaultsAndIsKept(String json) throws IOException {
        assertEquals(CraftronServerConfig.DEFAULTS, load(json));
        assertEquals(json, Files.readString(directory.resolve("craftron-server.json")));
    }

    @Test
    void permissions() throws IOException {
        CraftronServerConfig open = CraftronServerConfig.DEFAULTS;
        assertTrue(open.mayControl(false) && open.mayEditUrl(false));

        CraftronServerConfig fixedPage = load("{\"requireOpToEditUrl\": true}");
        assertTrue(fixedPage.mayControl(false));
        assertFalse(fixedPage.mayEditUrl(false));

        CraftronServerConfig closed = load("{\"allowGuestInteraction\": false}");
        assertFalse(closed.mayControl(false) || closed.mayEditUrl(false));

        for (CraftronServerConfig config : List.of(open, fixedPage, closed)) {
            assertTrue(config.mayControl(true) && config.mayEditUrl(true));
        }
    }

    @Test
    void readsAndClampsMediaConfigWithBackwardCompatibility() throws IOException {
        CraftronServerConfig legacy = load("{\"maxScreenWidth\": 12}");
        assertEquals(CraftronServerConfig.MediaConfig.DEFAULTS, legacy.media());
        assertTrue(legacy.media().enableMediaSignage());
        assertEquals(25576, legacy.media().mediaHttpPort());
        assertEquals(64, legacy.media().maxMediaFileMb());
        assertEquals(1024, legacy.media().maxTotalMediaMb());
        String migrated = Files.readString(directory.resolve("craftron-server.json"));
        assertTrue(migrated.contains("\"maxScreenWidth\": 12"), migrated);
        assertTrue(migrated.contains("\"enableMediaSignage\": true"), migrated);
        assertTrue(migrated.contains("\"maxMediaFileMb\": 64"), migrated);
        assertTrue(migrated.contains("\"enableCinemaPlayer\": true"), migrated);

        CraftronServerConfig clamped = load("""
                {
                  "enableMediaSignage": false,
                  "mediaHttpPort": 80,
                  "mediaPublicBaseUrl": "https://cdn.example.com/media///",
                  "maxMediaFileMb": 9999,
                  "maxTotalMediaMb": 100,
                  "requireOpToUploadMedia": false,
                  "mediaAdminToken": "  my-token  ",
                  "enableCinemaPlayer": false
                }""");
        assertFalse(clamped.media().enableMediaSignage());
        assertEquals(1024, clamped.media().mediaHttpPort());
        assertEquals("https://cdn.example.com/media", clamped.media().mediaPublicBaseUrl());
        assertEquals(512, clamped.media().maxMediaFileMb());
        assertEquals(512, clamped.media().maxTotalMediaMb());
        assertFalse(clamped.media().requireOpToUploadMedia());
        assertEquals("my-token", clamped.media().mediaAdminToken());
        assertFalse(clamped.media().enableCinemaPlayer());
    }
}

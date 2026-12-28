package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileDirectoryTest {
    @TempDir
    Path directory;

    @Test
    @DisplayName("A single game keeps using the usual directory with its existing cookies")
    void singleGameUsesPreferredDirectory() throws IOException {
        Path preferred = directory.resolve("browser-cache");
        Files.createDirectories(preferred);
        Files.writeString(preferred.resolve("Cookies"), "kept");

        for (int start = 0; start < 3; start++) {
            try (ProfileDirectory profile = ProfileDirectory.claim(preferred)) {
                assertEquals(preferred, profile.path());
            }
        }
        assertEquals("kept", Files.readString(preferred.resolve("Cookies")));
        assertEquals(1, directory.toFile().list().length);
    }

    @Test
    @DisplayName("Further games get their own directories, and freed ones are used again")
    void furtherGamesGetSeparateDirectories() throws IOException {
        Path preferred = directory.resolve("browser-cache");
        try (ProfileDirectory first = ProfileDirectory.claim(preferred);
             ProfileDirectory second = ProfileDirectory.claim(preferred);
             ProfileDirectory third = ProfileDirectory.claim(preferred)) {
            assertEquals(preferred, first.path());
            assertEquals(directory.resolve("browser-cache-2"), second.path());
            assertEquals(directory.resolve("browser-cache-3"), third.path());

            second.close();
            try (ProfileDirectory next = ProfileDirectory.claim(preferred)) {
                assertEquals(directory.resolve("browser-cache-2"), next.path());
            }
        }
    }

    @Test
    @DisplayName("The number of directories is limited")
    void limitsDirectories() throws IOException {
        Path preferred = directory.resolve("browser-cache");
        List<ProfileDirectory> claimed = new ArrayList<>();
        try {
            for (int i = 0; i < ProfileDirectory.MAX_DIRECTORIES; i++) {
                claimed.add(ProfileDirectory.claim(preferred));
            }
            assertThrows(IOException.class, () -> ProfileDirectory.claim(preferred));
        } finally {
            for (ProfileDirectory profile : claimed) {
                profile.close();
            }
        }
    }

    @Test
    @DisplayName("A claim holds across processes and ends when the other process is killed")
    void claimHoldsAcrossProcesses() throws Exception {
        Path preferred = directory.resolve("browser-cache");
        Process other = new ProcessBuilder(
                ProcessHandle.current().info().command().orElseThrow(),
                "-cp", System.getProperty("java.class.path"), OtherGame.class.getName(), preferred.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (BufferedReader output = new BufferedReader(new InputStreamReader(other.getInputStream()))) {
            assertEquals("claimed " + preferred, output.readLine());
            try (ProfileDirectory profile = ProfileDirectory.claim(preferred)) {
                assertEquals(directory.resolve("browser-cache-2"), profile.path());
            }
        } finally {
            other.destroyForcibly();
            assertTrue(other.waitFor(10, TimeUnit.SECONDS));
        }
        try (ProfileDirectory profile = ProfileDirectory.claim(preferred)) {
            assertEquals(preferred, profile.path());
        }
    }

    /** Stands for a second game: claims the directory and keeps it until it is killed. */
    static final class OtherGame {
        public static void main(String[] args) throws Exception {
            ProfileDirectory profile = ProfileDirectory.claim(Path.of(args[0]));
            System.out.println("claimed " + profile.path());
            Thread.sleep(60_000);
            profile.close();
        }
    }
}

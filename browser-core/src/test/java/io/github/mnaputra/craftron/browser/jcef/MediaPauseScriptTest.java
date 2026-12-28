package io.github.mnaputra.craftron.browser.jcef;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaPauseScriptTest {

    @Test
    void passesThePauseStateToTheScript() {
        assertTrue(MediaPauseScript.build(true).stripTrailing().endsWith("(true);"));
        assertTrue(MediaPauseScript.build(false).stripTrailing().endsWith("(false);"));
    }
}

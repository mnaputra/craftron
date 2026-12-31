package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignageUriTest {

    @Test
    void parsesSingleMediaAndNormalizesCase() {
        Optional<SignageUri> parsed = SignageUri.parse("  CRAFTRON://MEDIA/Promo_01/  ");
        assertTrue(parsed.isPresent());
        SignageUri uri = parsed.get();
        assertEquals(SignageUri.Kind.MEDIA, uri.kind());
        assertEquals(List.of("promo_01"), uri.mediaIds());
        assertEquals("promo_01", uri.primaryId());
        assertEquals("craftron://media/promo_01", uri.canonicalUri());
    }

    @Test
    void parsesSlideshowWithDefaultAndClampedInterval() {
        SignageUri def = SignageUri.parse("craftron://slideshow/a,b,c").orElseThrow();
        assertEquals(SignageUri.Kind.SLIDESHOW, def.kind());
        assertEquals(List.of("a", "b", "c"), def.mediaIds());
        assertEquals(SignageUri.DEFAULT_INTERVAL_SECONDS, def.intervalSeconds());
        assertEquals("craftron://slideshow/a,b,c?sec=8", def.canonicalUri());

        SignageUri custom = SignageUri.parse("CRAFTRON://SLIDESHOW/Gta6,Mela_01?sec=15").orElseThrow();
        assertEquals(15, custom.intervalSeconds());
        assertEquals("craftron://slideshow/gta6,mela_01?sec=15", custom.canonicalUri());

        SignageUri low = SignageUri.parse("craftron://slideshow/a,b?sec=0").orElseThrow();
        assertEquals(SignageUri.MIN_INTERVAL_SECONDS, low.intervalSeconds());

        SignageUri high = SignageUri.parse("craftron://slideshow/a,b?sec=99999").orElseThrow();
        assertEquals(SignageUri.MAX_INTERVAL_SECONDS, high.intervalSeconds());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "https://example.com/media/gta6",
            "craftron://media/",
            "craftron://media/../secret",
            "craftron://media/a/b",
            "craftron://other/gta6",
            "craftron://slideshow/a,,b",
            "craftron://slideshow/"
    })
    void rejectsInvalidUris(String raw) {
        assertFalse(SignageUri.isSignageUri(raw), raw);
    }

    @Test
    void parsesCinemaUrisWithAndWithoutSource() {
        SignageUri bare = SignageUri.parse("craftron://cinema").orElseThrow();
        assertEquals(SignageUri.Kind.CINEMA, bare.kind());
        assertEquals("main", bare.primaryId());
        assertEquals("", bare.sourceUrl());
        assertEquals("craftron://cinema/main", bare.canonicalUri());

        SignageUri named = SignageUri.parse("CRAFTRON://CINEMA/Hall_01/").orElseThrow();
        assertEquals("hall_01", named.primaryId());
        assertEquals("craftron://cinema/hall_01", named.canonicalUri());

        SignageUri withYt = SignageUri.parse("craftron://cinema/hall1?src=https%3A%2F%2Fyoutu.be%2FdQw4w9WgXcQ").orElseThrow();
        assertEquals(SignageUri.Kind.CINEMA, withYt.kind());
        assertEquals("hall1", withYt.primaryId());
        assertEquals("https://youtu.be/dQw4w9WgXcQ", withYt.sourceUrl());

        SignageUri withMedia = SignageUri.parse("craftron://cinema/hall1?src=/media/melaedit-vp9").orElseThrow();
        assertEquals("/media/melaedit-vp9", withMedia.sourceUrl());

        assertFalse(SignageUri.isSignageUri("craftron://cinema/hall1?src=javascript:alert(1)"));
        assertFalse(SignageUri.isSignageUri("craftron://cinema/hall1?src=file:///etc/passwd"));
        assertFalse(SignageUri.isSignageUri("craftron://cinema/hall1?src=/media/../secret"));
    }

    @Test
    void rejectsSlideshowExceedingMaxSlides() {
        StringBuilder sb = new StringBuilder("craftron://slideshow/");
        for (int i = 0; i < SignageUri.MAX_SLIDES + 1; i++) {
            if (i > 0) sb.append(',');
            sb.append("s").append(i);
        }
        assertFalse(SignageUri.isSignageUri(sb.toString()));
    }
}

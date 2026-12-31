package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaTypeTest {
    @Test
    void detectsAllSupportedMagicHeaders() {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0};
        byte[] gif87 = "GIF87a\0\0".getBytes(StandardCharsets.US_ASCII);
        byte[] gif89 = "GIF89a\0\0".getBytes(StandardCharsets.US_ASCII);
        byte[] webp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        byte[] mp4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] webm = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0x01, 0x00};

        assertEquals(Optional.of(MediaType.PNG), MediaType.detect(png, png.length));
        assertEquals(Optional.of(MediaType.JPEG), MediaType.detect(jpeg, jpeg.length));
        assertEquals(Optional.of(MediaType.GIF), MediaType.detect(gif87, gif87.length));
        assertEquals(Optional.of(MediaType.GIF), MediaType.detect(gif89, gif89.length));
        assertEquals(Optional.of(MediaType.WEBP), MediaType.detect(webp, webp.length));
        assertEquals(Optional.of(MediaType.MP4), MediaType.detect(mp4, mp4.length));
        assertEquals(Optional.of(MediaType.WEBM), MediaType.detect(webm, webm.length));

        assertTrue(MediaType.PNG.isImage());
        assertFalse(MediaType.PNG.isVideo());
        assertTrue(MediaType.MP4.isVideo());
        assertFalse(MediaType.MP4.isImage());
    }

    @Test
    void rejectsSpoofedAndShortHeaders() {
        byte[] html = "<html><body>not an mp4</body></html>".getBytes(StandardCharsets.UTF_8);
        byte[] wav = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'};
        byte[] tooShort = {(byte) 0x89, 0x50};

        assertEquals(Optional.empty(), MediaType.detect(html, html.length));
        assertEquals(Optional.empty(), MediaType.detect(wav, wav.length));
        assertEquals(Optional.empty(), MediaType.detect(tooShort, tooShort.length));
        assertEquals(Optional.empty(), MediaType.detect(null, 0));
        assertEquals(Optional.empty(), MediaType.detect(html, 0));
    }
}

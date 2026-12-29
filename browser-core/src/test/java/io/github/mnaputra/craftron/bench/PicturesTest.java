package io.github.mnaputra.craftron.bench;

import org.junit.jupiter.api.Test;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PicturesTest {
    private static ByteBuffer picture(int width, int height, java.util.function.IntBinaryOperator color) {
        ByteBuffer bgra = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                bgra.putInt((y * width + x) * 4, 0xFF000000 | color.applyAsInt(x, y));
            }
        }
        return bgra;
    }

    private static byte[] i420(I420Frame frame) {
        ByteBuffer target = ByteBuffer.allocate(I420Frame.byteCount(frame.width(), frame.height()));
        frame.writeTo(target);
        assertEquals(0, target.remaining());
        return target.array();
    }

    @Test
    void knownColorsHaveTheValuesOfTheStandard() {
        int[][] expected = {{0x000000, 16, 128, 128}, {0xFFFFFF, 235, 128, 128}, {0xFF0000, 82, 90, 240}, {0x0000FF, 41, 240, 110}};
        for (int[] color : expected) {
            I420Frame frame = new I420Frame(4, 2);
            frame.update(picture(4, 2, (x, y) -> color[0]), null);
            byte[] data = i420(frame);
            assertEquals(color[1], data[0] & 0xFF, 1);
            assertEquals(color[2], data[8] & 0xFF, 1);
            assertEquals(color[3], data[10] & 0xFF, 1);
        }
    }

    @Test
    void colorsSurviveTheWayThereAndBackAlsoWithOddSizes() {
        for (int[] size : new int[][] {{64, 36}, {33, 17}}) {
            int width = size[0];
            int height = size[1];
            // Neighbors alike, because four pixels share their color
            ByteBuffer original = picture(width, height, (x, y) -> (x / 2 * 7) << 16 | (y / 2 * 13) << 8 | (x / 2 + y / 2) * 5);
            I420Frame frame = new I420Frame(width, height);
            frame.update(original, null);
            ByteBuffer result = ByteBuffer.allocateDirect(width * height * 4);
            byte[] data = i420(frame);
            byte[] shifted = new byte[data.length + 4];
            System.arraycopy(data, 0, shifted, 4, data.length);
            I420Frame.toBgra(shifted, 4, width, height, result);
            for (int i = 0; i < original.capacity(); i++) {
                assertEquals(original.get(i) & 0xFF, result.get(i) & 0xFF, 5, "byte " + i + " of " + width + "x" + height);
            }
        }
    }

    @Test
    void convertingOnlyTheChangedPartsGivesTheSameAsEverything() {
        Random random = new Random(5);
        int width = 61;
        int height = 41;
        int[] pixels = random.ints(width * height, 0, 0x1000000).toArray();
        I420Frame partly = new I420Frame(width, height);
        partly.update(picture(width, height, (x, y) -> pixels[y * width + x]), null);
        for (int round = 0; round < 200; round++) {
            Rectangle dirty = new Rectangle(random.nextInt(width), random.nextInt(height), 1 + random.nextInt(20), 1 + random.nextInt(20));
            dirty = dirty.intersection(new Rectangle(0, 0, width, height));
            for (int y = dirty.y; y < dirty.y + dirty.height; y++) {
                for (int x = dirty.x; x < dirty.x + dirty.width; x++) {
                    pixels[y * width + x] = random.nextInt(0x1000000);
                }
            }
            ByteBuffer picture = picture(width, height, (x, y) -> pixels[y * width + x]);
            partly.update(picture, new Rectangle[] {dirty});
            I420Frame whole = new I420Frame(width, height);
            whole.update(picture, null);
            assertArrayEquals(i420(whole), i420(partly), "round " + round);
        }
    }

    @Test
    void thumbnailsTellPicturesApart() {
        ByteBuffer red = picture(160, 90, (x, y) -> 0xC02010);
        ByteBuffer blue = picture(160, 90, (x, y) -> 0x1020C0);
        assertEquals(0, Thumbnail.difference(Thumbnail.of(red, 160, 90), Thumbnail.of(red, 160, 90)));
        assertTrue(Thumbnail.difference(Thumbnail.of(red, 160, 90), Thumbnail.of(blue, 160, 90)) > 100);
        ByteBuffer flash = picture(160, 90, (x, y) -> x >= 140 && x < 150 ? 0xFFFFFF : 0);
        assertEquals(255, Thumbnail.brightness(Thumbnail.of(flash, 160, 90), 14, 7));
        assertEquals(0, Thumbnail.brightness(Thumbnail.of(flash, 160, 90), 13, 7));
    }

    @Test
    void readsTheFrameNumberFromThePicture() {
        long number = 0xA5F00123L;
        ByteBuffer marked = picture(300, 20, (x, y) ->
                x < 256 && y < 8 && (number >> (31 - x / 8) & 1) == 1 ? 0xF8FAF9 : 0x050303);
        assertEquals(number, TimeMarker.read(marked, 300));
        assertEquals(-1, TimeMarker.read(picture(300, 20, (x, y) -> 0x808080), 300));
    }
}

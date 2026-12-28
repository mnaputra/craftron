package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DirtyRegionTest {
    private static final Rectangle FULL = new Rectangle(0, 0, 100, 100);

    private final DirtyRegion region = new DirtyRegion();

    @BeforeEach
    void setUp() {
        region.setFull(100, 100);
        region.clear();
    }

    @Test
    void mergesOverlappingAndTouchingRectangles() {
        region.add(0, 0, 10, 10);
        region.add(2, 2, 3, 3);
        region.add(10, 0, 10, 10);
        assertEquals(List.of(new Rectangle(0, 0, 20, 10)), rects());
    }

    @Test
    void clipsToTheFrame() {
        region.add(-5, 95, 10, 10);
        region.add(200, 200, 5, 5);
        region.add(3, 3, 0, 7);
        region.add(3, 3, -2, 7);
        assertEquals(List.of(new Rectangle(0, 95, 5, 5)), rects());
    }

    @Test
    void fallsBackToFullFrameAboveThreshold() {
        region.add(0, 0, 100, 25);
        region.add(0, 70, 100, 30);
        assertEquals(2, rects().size(), "exactly 55% dirty");
        region.add(50, 50, 1, 1);
        assertEquals(List.of(FULL), rects());
        region.add(1, 1, 5, 5);
        assertEquals(List.of(FULL), rects());
    }

    @Test
    void keepsCoveringEverythingWithinTheRectangleLimit() {
        Random random = new Random(7);
        for (int round = 0; round < 500; round++) {
            region.clear();
            boolean[] dirty = new boolean[100 * 100];
            for (int i = 0; i < 30; i++) {
                Rectangle r = new Rectangle(random.nextInt(98), random.nextInt(98), 1 + random.nextInt(3), 1 + random.nextInt(3));
                region.add(r.x, r.y, r.width, r.height);
                for (int y = r.y; y < Math.min(100, r.y + r.height); y++) {
                    for (int x = r.x; x < Math.min(100, r.x + r.width); x++) {
                        dirty[y * 100 + x] = true;
                    }
                }
                assertTrue(rects().size() <= DirtyRegion.MAX_RECTS);
            }
            List<Rectangle> rects = rects();
            for (int i = 0; i < dirty.length; i++) {
                int x = i % 100;
                int y = i / 100;
                assertTrue(!dirty[i] || rects.stream().anyMatch(r -> r.contains(x, y)), "lost " + x + "," + y);
            }
        }
    }

    private List<Rectangle> rects() {
        List<Rectangle> rects = new ArrayList<>();
        region.forEach((x, y, w, h) -> rects.add(new Rectangle(x, y, w, h)));
        return rects;
    }
}

package io.github.mnaputra.craftron.browser.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ByteRangeTest {
    @Test
    void parsesStandardOpenAndSuffixRanges() {
        var r1 = assertInstanceOf(ByteRange.Valid.class, ByteRange.parse("bytes=0-99", 1000)).range();
        assertEquals(0, r1.start());
        assertEquals(99, r1.end());
        assertEquals(100, r1.length());
        assertEquals("bytes 0-99/1000", r1.contentRangeHeader(1000));

        var r2 = assertInstanceOf(ByteRange.Valid.class, ByteRange.parse("bytes=100-", 1000)).range();
        assertEquals(100, r2.start());
        assertEquals(999, r2.end());

        var r3 = assertInstanceOf(ByteRange.Valid.class, ByteRange.parse("bytes=-50", 1000)).range();
        assertEquals(950, r3.start());
        assertEquals(999, r3.end());

        var clampedEnd = assertInstanceOf(ByteRange.Valid.class, ByteRange.parse("bytes=900-5000", 1000)).range();
        assertEquals(900, clampedEnd.start());
        assertEquals(999, clampedEnd.end());

        var clampedSuffix = assertInstanceOf(ByteRange.Valid.class, ByteRange.parse("bytes=-5000", 100)).range();
        assertEquals(0, clampedSuffix.start());
        assertEquals(99, clampedSuffix.end());
    }

    @Test
    void returnsUnsatisfiableForOutOfBoundsRanges() {
        assertInstanceOf(ByteRange.Unsatisfiable.class, ByteRange.parse("bytes=1000-", 1000));
        assertInstanceOf(ByteRange.Unsatisfiable.class, ByteRange.parse("bytes=500-400", 1000));
        assertInstanceOf(ByteRange.Unsatisfiable.class, ByteRange.parse("bytes=-0", 1000));
        assertInstanceOf(ByteRange.Unsatisfiable.class, ByteRange.parse("bytes=0-1", 0));
    }

    @Test
    void ignoresAbsentMultiOrNonBytesRanges() {
        assertInstanceOf(ByteRange.Ignored.class, ByteRange.parse(null, 1000));
        assertInstanceOf(ByteRange.Ignored.class, ByteRange.parse("", 1000));
        assertInstanceOf(ByteRange.Ignored.class, ByteRange.parse("items=0-10", 1000));
        assertInstanceOf(ByteRange.Ignored.class, ByteRange.parse("bytes=0-10, 20-30", 1000));
        assertInstanceOf(ByteRange.Ignored.class, ByteRange.parse("bytes=abc-def", 1000));
    }
}

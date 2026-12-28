package io.github.mnaputra.craftron.browser.jcef;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageReportTest {
    @Test
    void pageWithoutMedia() {
        PageReport report = PageReport.parse("42,0,480,0", 5);
        assertNotNull(report);
        assertEquals(0, report.scrollX());
        assertEquals(480, report.scrollY());
        assertEquals(42, report.document());
        assertNull(report.media());
    }

    @Test
    void playingVideoAdvancesBetweenReports() {
        PageReport report = PageReport.parse("42,0,0,1,921600,1,1,0,12.500,213.000,1.5,7", 1_000_000_000L);
        assertNotNull(report);
        assertEquals(921600, report.mediaArea());
        assertTrue(report.media().playing());
        assertTrue(report.media().settled());
        assertFalse(report.media().adShowing());
        assertEquals(213, report.media().duration());
        assertEquals(7, report.media().changes());
        assertEquals(12.5, report.media().timeAt(1_000_000_000L), 1e-9);
        assertEquals(15.5, report.media().timeAt(3_000_000_000L), 1e-9);
        assertEquals(213, report.media().timeAt(3_000_000_000_000L), 1e-9);
    }

    @Test
    void pausedOrBufferingVideoStandsStill() {
        for (String state : new String[]{"0,1", "1,0"}) {
            PageReport report = PageReport.parse("42,0,0,1,1," + state + ",0,12.5,213,1,0", 0);
            assertNotNull(report);
            assertEquals(12.5, report.media().timeAt(9_000_000_000L), 1e-9);
        }
    }

    @Test
    void advertisementAndLiveStream() {
        PageReport report = PageReport.parse("42,0,0,1,1,1,1,1,3,-1,1,0", 0);
        assertNotNull(report);
        assertTrue(report.media().adShowing());
        assertEquals(Double.POSITIVE_INFINITY, report.media().duration());
    }

    @Test
    void absurdValuesAreClamped() {
        PageReport report = PageReport.parse("42,-5,1e300,1,1,1,1,0,-3,100,1000,1e300", 0);
        assertNotNull(report);
        assertEquals(0, report.scrollX());
        assertTrue(report.scrollY() > 0);
        assertEquals(0, report.media().timeSeconds());
        assertEquals(16, report.media().rate());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"42,0,0", "42,a,b,0", "42,0,0,0,0", "42,NaN,0,0", "42,0,Infinity,0", "x,0,0,0",
            "42,0,0,1,1,1,1,0,NaN,100,1,0", "42,0,0,1,1,1,1,0,3,100,1", ",,,"})
    void malformedMessagesAreIgnored(String message) {
        assertNull(PageReport.parse(message, 0));
    }

    @Test
    void oversizedMessageIsIgnored() {
        assertNull(PageReport.parse("42,0,0," + "0".repeat(10_000), 0));
    }
}

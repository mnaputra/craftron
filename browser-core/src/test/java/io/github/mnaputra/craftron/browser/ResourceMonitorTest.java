package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceMonitorTest {

    @Test
    void warnsOnlyWhenJavaMayTakeMoreThanHalfOfTheComputer() {
        String warning = ResourceMonitor.memoryWarning(10773, 16159).orElseThrow();
        assertTrue(warning.contains("10773 of this computer's 16159 MB"), warning);
        assertTrue(ResourceMonitor.memoryWarning(8193, 16384).isPresent());
        assertTrue(ResourceMonitor.memoryWarning(8192, 16384).isEmpty());
        assertTrue(ResourceMonitor.memoryWarning(4422, 16159).isEmpty());
    }

    @Test
    void countsCpuTimeOfNewAndRunningProcessesOnly() {
        Map<Long, Duration> before = Map.of(1L, Duration.ofSeconds(10), 2L, Duration.ofSeconds(50));
        Map<Long, Duration> after = Map.of(1L, Duration.ofSeconds(13), 3L, Duration.ofSeconds(4));
        assertEquals(Duration.ofSeconds(7), ResourceMonitor.spentSince(before, after));
        // A process ID can be reused by a younger process
        assertEquals(Duration.ZERO, ResourceMonitor.spentSince(before, Map.of(2L, Duration.ofSeconds(1))));
    }

    @Test
    void samplesThisProcess() {
        ResourceMonitor.Sample sample = new ResourceMonitor().sample();
        assertTrue(sample.computerTotal() > 0 && sample.computerUsed() <= sample.computerTotal(), sample.toString());
        assertTrue(sample.heapUsed() > 0 && sample.heapUsed() <= sample.heapReserved(), sample.toString());
        assertTrue(sample.gameCpu() >= 0 && sample.chromiumCpu() >= 0, sample.toString());
    }

    @Test
    void readsAsOneLine() {
        assertEquals(
                "computer memory 9100 of 16159 MB | Java heap 878 MB used, 2230 MB reserved, 4422 MB allowed, buffers 17 MB"
                        + " | CPU computer 41%, game 22%, Chromium 5% (8 processes)",
                new ResourceMonitor.Sample(9100, 16159, 878, 2230, 4422, 17, 41, 22, 5, 8).toString());
    }
}

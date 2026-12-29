package io.github.mnaputra.craftron.browser;

import com.sun.management.OperatingSystemMXBean;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Measures what the game and its Chromium processes use, to tell a leak from a heavy page or a full computer.
 * <p>
 * Java offers no memory figure for other processes, so Chromium's is not part of a {@link Sample}; the memory used
 * on the whole computer includes it. Listing processes takes a while on Windows: not for the render thread.
 */
public final class ResourceMonitor {
    private static final long MEGABYTE = 1024L * 1024L;

    private final OperatingSystemMXBean system =
            (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private long sampledNanos = System.nanoTime();
    private long gameCpuNanos = system.getProcessCpuTime();
    private Map<Long, Duration> chromiumCpu = chromiumCpuTimes();

    public ResourceMonitor() {
        system.getCpuLoad(); // Always covers the time since the previous call
    }

    /**
     * Memory in megabytes, CPU as percentage of the whole computer since the previous sample.
     *
     * @param heapUsed     Java objects, including those no longer needed but not yet cleaned up
     * @param heapReserved what Java took from the computer for them; it rarely gives any back
     * @param heapMax      how far Java may let that grow
     * @param buffers      memory outside the heap for frames, textures and network data
     */
    public record Sample(
            long computerUsed,
            long computerTotal,
            long heapUsed,
            long heapReserved,
            long heapMax,
            long buffers,
            int computerCpu,
            int gameCpu,
            int chromiumCpu,
            int chromiumProcesses
    ) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "computer memory %d of %d MB | Java heap %d MB used, %d MB reserved, %d MB allowed, buffers %d MB"
                            + " | CPU computer %d%%, game %d%%, Chromium %d%% (%d processes)",
                    computerUsed, computerTotal, heapUsed, heapReserved, heapMax, buffers,
                    computerCpu, gameCpu, chromiumCpu, chromiumProcesses);
        }
    }

    public synchronized Sample sample() {
        long now = System.nanoTime();
        long gameCpu = system.getProcessCpuTime();
        Map<Long, Duration> chromium = chromiumCpuTimes();
        long available = Math.max(1L, now - sampledNanos) * Runtime.getRuntime().availableProcessors();
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        long buffers = 0L;
        for (BufferPoolMXBean pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
            buffers += Math.max(0L, pool.getMemoryUsed());
        }
        long total = system.getTotalMemorySize();

        Sample sample = new Sample(
                (total - system.getFreeMemorySize()) / MEGABYTE,
                total / MEGABYTE,
                heap.getUsed() / MEGABYTE,
                heap.getCommitted() / MEGABYTE,
                heap.getMax() / MEGABYTE,
                buffers / MEGABYTE,
                (int) Math.round(Math.max(0.0, system.getCpuLoad()) * 100.0),
                percent(gameCpu - gameCpuNanos, available),
                percent(spentSince(chromiumCpu, chromium).toNanos(), available),
                chromium.size()
        );
        sampledNanos = now;
        gameCpuNanos = gameCpu;
        chromiumCpu = chromium;
        return sample;
    }

    /**
     * @return a warning if Java may take so much memory that Chromium, other programs, or a second game run out
     */
    public Optional<String> memoryWarning() {
        return memoryWarning(Runtime.getRuntime().maxMemory() / MEGABYTE, system.getTotalMemorySize() / MEGABYTE);
    }

    static Optional<String> memoryWarning(long heapMax, long computerTotal) {
        if (heapMax <= computerTotal / 2) {
            return Optional.empty();
        }
        return Optional.of(String.format(Locale.ROOT,
                "The game may use up to %d of this computer's %d MB of memory, and Java fills that before cleaning up."
                        + " If the game stutters, lower its memory (-Xmx) in the launcher so Chromium and other"
                        + " programs keep enough.",
                heapMax, computerTotal));
    }

    /**
     * CPU time spent between two listings; processes that ended in between are left out.
     */
    static Duration spentSince(Map<Long, Duration> before, Map<Long, Duration> after) {
        Duration spent = Duration.ZERO;
        for (Map.Entry<Long, Duration> process : after.entrySet()) {
            Duration difference = process.getValue().minus(before.getOrDefault(process.getKey(), Duration.ZERO));
            if (difference.isPositive()) {
                spent = spent.plus(difference);
            }
        }
        return spent;
    }

    private static int percent(long nanos, long available) {
        return (int) Math.round(100.0 * Math.max(0L, nanos) / available);
    }

    /** Chromium's helpers are the only processes the game starts. */
    private static Map<Long, Duration> chromiumCpuTimes() {
        Map<Long, Duration> times = new HashMap<>();
        ProcessHandle.current().descendants().forEach(process ->
                times.put(process.pid(), process.info().totalCpuDuration().orElse(Duration.ZERO)));
        return times;
    }
}

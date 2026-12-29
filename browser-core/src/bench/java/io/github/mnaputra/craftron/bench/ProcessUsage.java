package io.github.mnaputra.craftron.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/**
 * CPU time and memory of a process and everything it started. Memory means private memory, which is what Windows' Task
 * Manager shows: pages shared with other processes, like Chromium's program code, would otherwise count many times.
 */
final class ProcessUsage {
    private static final long MEGABYTE = 1024 * 1024;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    /** @param cpu CPU time spent so far by process */
    record CpuSnapshot(long nanos, Map<Long, Duration> cpu) {
        /** Cores used since an earlier snapshot; 1.0 is one core at full load. */
        double coresSince(CpuSnapshot before) {
            return cpu.keySet().stream().mapToDouble(pid -> coresSince(before, pid)).sum();
        }

        double coresSince(CpuSnapshot before, long pid) {
            Duration spent = cpu.getOrDefault(pid, Duration.ZERO).minus(before.cpu.getOrDefault(pid, Duration.ZERO));
            return Math.max(0.0, spent.toNanos()) / (nanos - before.nanos);
        }
    }

    /** @param role {@code java} or Chromium's name for the kind of process */
    record Process(long pid, String role, double megabytes) {}

    private ProcessUsage() {}

    /** @param excluded a started process that is measured on its own, with everything it started; or -1 */
    static CpuSnapshot cpu(ProcessHandle root, long excluded) {
        Map<Long, Duration> cpu = new HashMap<>();
        collect(root, excluded, cpu);
        return new CpuSnapshot(System.nanoTime(), cpu);
    }

    private static void collect(ProcessHandle process, long excluded, Map<Long, Duration> cpu) {
        if (process.pid() == excluded) {
            return;
        }
        cpu.put(process.pid(), process.info().totalCpuDuration().orElse(Duration.ZERO));
        process.children().forEach(child -> collect(child, excluded, cpu));
    }

    /** Takes a second or two on Windows, so not while CPU use is being measured. Empty if it cannot be found out. */
    static Map<Long, Process> memory(CpuSnapshot processes) {
        Map<Long, Process> result = new TreeMap<>();
        try {
            if (WINDOWS) {
                readWindows(processes, result);
            } else {
                for (long pid : processes.cpu().keySet()) {
                    readLinux(pid, result);
                }
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            System.out.println("Memory of the processes is unknown: " + e);
        }
        return result;
    }

    private static void readLinux(long pid, Map<Long, Process> result) throws IOException {
        Path directory = Path.of("/proc", Long.toString(pid));
        try {
            long kilobytes = 0;
            for (String line : Files.readAllLines(directory.resolve("smaps_rollup"))) {
                if (line.startsWith("Private_")) {
                    kilobytes += Long.parseLong(line.replaceAll("\\D", ""));
                }
            }
            String command = Files.readString(directory.resolve("cmdline")).replace('\0', ' ');
            result.put(pid, new Process(pid, role(command), kilobytes / 1024.0));
        } catch (java.nio.file.NoSuchFileException e) {
            // Ended in the meantime
        }
    }

    private static void readWindows(CpuSnapshot processes, Map<Long, Process> result) throws IOException, InterruptedException {
        // Computers with broken performance counters get the slightly larger figure of memory reserved for the process.
        // Only the kind of process leaves PowerShell, not the command line with the user's directories
        String script = """
                $ProgressPreference = 'SilentlyContinue'
                $kind = @{}
                Get-CimInstance Win32_Process -Property ProcessId,CommandLine | ForEach-Object {
                  if ($_.CommandLine -match '--type=([a-z-]+)') { $kind["$($_.ProcessId)"] = '--type=' + $Matches[1] }
                }
                $counters = Get-CimInstance Win32_PerfRawData_PerfProc_Process -Property IDProcess,WorkingSetPrivate -ErrorAction SilentlyContinue
                if ($counters) {
                  $counters | ForEach-Object { '{0};{1};{2}' -f $_.IDProcess, $_.WorkingSetPrivate, $kind["$($_.IDProcess)"] }
                } else {
                  Get-CimInstance Win32_Process -Property ProcessId,PrivatePageCount | ForEach-Object {
                    '{0};{1};{2}' -f $_.ProcessId, $_.PrivatePageCount, $kind["$($_.ProcessId)"] }
                }
                """;
        java.lang.Process powershell = new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand",
                Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE)))
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        powershell.getOutputStream().close();
        String output = new String(powershell.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        powershell.waitFor(20, TimeUnit.SECONDS);
        output.lines().map(line -> line.strip().split(";", -1)).filter(parts -> parts.length == 3).forEach(parts -> {
            long pid = Long.parseLong(parts[0]);
            if (processes.cpu().containsKey(pid)) {
                result.put(pid, new Process(pid, role(parts[2]), (double) Long.parseLong(parts[1]) / MEGABYTE));
            }
        });
    }

    static String role(String commandLine) {
        int start = commandLine.indexOf("--type=");
        if (start < 0) {
            return "java";
        }
        return commandLine.substring(start + 7).split(" ", 2)[0];
    }
}

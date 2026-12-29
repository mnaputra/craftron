package io.github.mnaputra.craftron.bench;

import com.google.gson.JsonObject;
import com.sun.management.OperatingSystemMXBean;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Collects results as Markdown and compares them with the gate of the Milestone 6 specification. */
final class Report {
    private static final double MAX_HOST_CORES = 1.0;
    private static final double TARGET_HOST_CORES = 0.65;
    private static final double MAX_VIEWER_MB = 150;
    private static final double MAX_LATENCY_MS = 1000;
    /** Memory that comes and goes with the content; a leak adds more than this in five minutes. */
    private static final double MAX_GROWTH_MB = 40;
    private static final int MAX_QUEUE = 30;

    /** CPU in cores, memory in megabytes. {@code audioSkew} is {@code null} if the page has no known beeps. */
    record Stream(String page, String quality, String pull, double hostExtra, double hostJava, double encoderPage,
                  double paints, double encoded, double shown, double kbps, double latency, double latency95, double longestGap,
                  double viewer, double viewerJava, double decoderMb, double chromiumMb, double colorDifference, String audio,
                  Double audioSkew) {}

    /** @param memory host's and viewer's Chromium over time */
    record Endurance(String page, double seconds, boolean alive, List<double[]> memory, int encoderQueue, int sendQueue,
                     int decoderQueue, int playoutQueue, int errors, double shown, double longestGap, int keyframeRequests,
                     double latency95, double worstColorDifference) {
        /** Second half against the first, without the start. */
        double growth(int side) {
            int from = Math.min(2, memory.size() - 1);
            int middle = (from + memory.size()) / 2;
            return average(side, middle, memory.size()) - average(side, from, Math.max(from + 1, middle));
        }

        private double average(int side, int from, int to) {
            return memory.subList(from, to).stream().mapToDouble(sample -> sample[side]).average().orElse(Double.NaN);
        }
    }

    private final StringBuilder computer = new StringBuilder();
    private final List<String> pushRows = new ArrayList<>();
    private final List<String> audioRows = new ArrayList<>();
    private final List<String> dropRows = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private final List<Stream> streams = new ArrayList<>();
    private Endurance endurance;
    private String pushPath = "";
    private String pullPath = "";

    Report(String chromiumVersion) {
        OperatingSystemMXBean system = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        computer.append(format("%s %s, %s, %d logical cores, %d MB memory, Chromium %s, Java %s",
                System.getProperty("os.name"), System.getProperty("os.version"), processor(),
                system.getAvailableProcessors(), system.getTotalMemorySize() / 1024 / 1024, chromiumVersion,
                System.getProperty("java.version")));
    }

    private static String processor() {
        try {
            return Files.lines(Path.of("/proc/cpuinfo")).filter(line -> line.startsWith("model name"))
                    .map(line -> line.substring(line.indexOf(':') + 1).trim()).findFirst().orElse("unknown processor");
        } catch (IOException e) {
            return System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "unknown processor");
        }
    }

    private static String format(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }

    void capabilities(JsonObject json) {
        if (computer.indexOf("Encoders in hardware") >= 0) {
            return;
        }
        computer.append("\n\nEncoders in hardware: ");
        json.getAsJsonObject("codecs").entrySet().forEach(codec -> computer.append(codec.getKey()).append(' ')
                .append(codec.getValue().getAsJsonObject().get("prefer-hardware").getAsBoolean() ? "yes" : "no")
                .append(codec.getValue().getAsJsonObject().get("no-preference").getAsBoolean() ? "" : " (nor in software)")
                .append(", "));
        computer.setLength(computer.length() - 2);
    }

    void pushPath(String label) {
        pushPath = label;
    }

    void pullPath(String label) {
        pullPath = label;
    }

    void blankPage(boolean hasWebCodecs) {
        computer.append("\n\nWebCodecs on about:blank: ").append(hasWebCodecs ? "yes" : "no, only on pages served from 127.0.0.1");
    }

    void note(String text) {
        if (!notes.contains(text)) {
            notes.add(text);
        }
    }

    /** One measurement of a way to the encoder page. CPU in cores, times in milliseconds. */
    record PushRun(double extra, double java, double page, double encoded, double prepare, double latency, double latency95,
                   String error) {
        double perFrameMs() {
            return error != null || encoded < 5 ? Double.MAX_VALUE : extra * 1000 / encoded;
        }
    }

    static double medianPerFrame(List<PushRun> runs) {
        return median(runs).perFrameMs();
    }

    private static PushRun median(List<PushRun> runs) {
        return runs.stream().sorted(Comparator.comparingDouble(PushRun::perFrameMs)).toList().get(runs.size() / 2);
    }

    void push(String path, List<PushRun> runs) {
        PushRun run = median(runs);
        String range = runs.size() == 1 ? "" : format(" (%.0f-%.0f)", runs.stream().mapToDouble(PushRun::extra).min().orElseThrow() * 100,
                runs.stream().mapToDouble(PushRun::extra).max().orElseThrow() * 100);
        pushRows.add(format("| %s | %.0f%%%s | %.0f%% | %.0f%% | %.0f%% | %.1f | %.1f ms | %.1f ms | %.0f / %.0f ms | %s |", path,
                run.extra * 100, range, run.java * 100, run.page * 100, (run.extra - run.java - run.page) * 100, run.encoded,
                run.extra * 1000 / run.encoded, run.prepare, run.latency, run.latency95, run.error == null ? "" : run.error));
    }

    void stream(Stream stream) {
        streams.add(stream);
    }

    void audio(String source, String state, long packets, double peak) {
        audioRows.add(format("| %s | %s | %d | %.2f |", source, state, packets, peak));
    }

    void drops(String policy, double share, double shown, double longestGap, double kbps, double worstColor) {
        dropRows.add(format("| %s | %.0f%% | %.1f | %.0f ms | %.0f | %.1f |", policy, share * 100, shown, longestGap, kbps, worstColor));
    }

    void endurance(Endurance result) {
        endurance = result;
    }

    private static String gate(String criterion, String limit, String measured, boolean passed) {
        if (measured.contains("NaN")) {
            return format("| %s | %s | could not be measured | ? |\n", criterion, limit);
        }
        return format("| %s | %s | %s | %s |\n", criterion, limit, measured, passed ? "**pass**" : "**FAIL**");
    }

    String toMarkdown() {
        StringBuilder text = new StringBuilder("# Craftron stream benchmark\n\n").append(computer).append("\n\n");
        List<Stream> full = streams.stream().filter(s -> s.quality.equals("720p30") && s.pull.equals(pullPath)).toList();
        if (!full.isEmpty()) {
            Stream host = full.stream().max((a, b) -> Double.compare(a.hostExtra, b.hostExtra)).orElseThrow();
            double latency = full.stream().mapToDouble(Stream::latency95).max().orElseThrow();
            double page = full.stream().mapToDouble(Stream::decoderMb).max().orElseThrow();
            double all = full.stream().mapToDouble(Stream::chromiumMb).max().orElseThrow();
            text.append("## Gate (720p30, highest value of all pages)\n\n| Criterion | Limit | Measured | |\n|---|---|---|---|\n");
            text.append(gate("Extra CPU of the host", "< 100% of a core, target 65%", format("%.0f%% (%s)%s", host.hostExtra * 100,
                    host.page, host.hostExtra <= TARGET_HOST_CORES ? "" : ", above the target"), host.hostExtra < MAX_HOST_CORES));
            text.append(gate("Memory of the decoder page", "< 150 MB", format("%.0f MB", page), page < MAX_VIEWER_MB));
            text.append(gate("Memory of the viewer's whole Chromium", "< 150 MB", format("%.0f MB", all), all < MAX_VIEWER_MB));
            text.append(gate("Capture to frame buffer, 95th percentile", "< 1000 ms", format("%.0f ms", latency), latency < MAX_LATENCY_MS));
        }
        if (endurance != null) {
            Endurance e = endurance;
            if (full.isEmpty()) {
                text.append("## Gate\n\n| Criterion | Limit | Measured | |\n|---|---|---|---|\n");
            }
            int queue = Math.max(Math.max(e.encoderQueue, e.sendQueue), Math.max(e.decoderQueue, e.playoutQueue));
            text.append(gate(format("%.0f s of %s, 20%% of the delta frames dropped", e.seconds, e.page), "no crash, no errors",
                    format("%d decoder errors", e.errors), e.alive && e.errors == 0));
            text.append(gate("Memory growth, second half against first", "< 40 MB",
                    format("host %+.0f MB, viewer %+.0f MB", e.growth(0), e.growth(1)),
                    e.growth(0) < MAX_GROWTH_MB && e.growth(1) < MAX_GROWTH_MB));
            text.append(gate("Longest queue anywhere", "bounded, < 30", format("%d (encoder %d, sending %d, decoder %d, playout %d)",
                    queue, e.encoderQueue, e.sendQueue, e.decoderQueue, e.playoutQueue), queue < MAX_QUEUE));
            text.append(gate("Recovery from dropped frames", "next keyframe (2 s)", format("longest gap %.0f ms, %.1f frames/s shown, %d keyframes asked for",
                    e.longestGap, e.shown, e.keyframeRequests), e.longestGap < 2500));
        }
        notes.forEach(note -> text.append("\n> ").append(note).append('\n'));
        if (!pushRows.isEmpty()) {
            text.append("\n## Java to the encoder page, 720p30 video\n\nCPU in percent of one core, on top of the page itself. Where paths are close: median of three runs, and their range.\n\n"
                    + "| Path | Extra CPU | Java | Encoder page | Rest of Chromium | Frames/s | CPU per frame | On the paint thread | Capture to VP8 (median / 95%) | |\n"
                    + "|---|---|---|---|---|---|---|---|---|---|\n");
            pushRows.forEach(row -> text.append(row).append('\n'));
        }
        if (!streams.isEmpty()) {
            text.append("\n## Whole stream (").append("to the encoder by ").append(pushPath).append(", from the decoder by ").append(pullPath)
                    .append(" unless noted)\n\n### Host\n\n"
                    + "| Page | Quality | Extra CPU | Java | Encoder page | Painted/s | Encoded/s | kbit/s |\n|---|---|---|---|---|---|---|---|\n");
            streams.forEach(s -> text.append(format("| %s | %s | %.0f%% | %.0f%% | %.0f%% | %.1f | %.1f | %.0f |\n", s.page, s.quality,
                    s.hostExtra * 100, s.hostJava * 100, s.encoderPage * 100, s.paints, s.encoded, s.kbps)));
            text.append("\n### Viewer\n\n| Page | Quality | Way back to Java | CPU | of it Java | Shown/s | Latency (median / 95%) | Longest gap"
                    + " | Decoder page | All of Chromium | Color difference (0-255) | Sound | Sound after picture |\n"
                    + "|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
            streams.forEach(s -> text.append(format("| %s | %s | %s | %.0f%% | %.0f%% | %.1f | %.0f / %.0f ms | %.0f ms | %.0f MB | %.0f MB | %.1f | %s | %s |\n",
                    s.page, s.quality, s.pull, s.viewer * 100, s.viewerJava * 100, s.shown, s.latency, s.latency95, s.longestGap,
                    s.decoderMb, s.chromiumMb, s.colorDifference, s.audio, s.audioSkew == null ? "" : format("%+.0f ms", s.audioSkew))));
        }
        if (!audioRows.isEmpty()) {
            text.append("\n## Capturing sound\n\n| Media | Result | Opus packets | Loudest sample |\n|---|---|---|---|\n");
            audioRows.forEach(row -> text.append(row).append('\n'));
        }
        if (!dropRows.isEmpty()) {
            text.append("\n## Dropping 20% of the frames on the way, 720p30 video\n\n"
                    + "| What is dropped | Share | Shown/s | Longest gap | kbit/s | Worst color difference |\n|---|---|---|---|---|---|\n");
            dropRows.forEach(row -> text.append(row).append('\n'));
        }
        return text.toString();
    }
}

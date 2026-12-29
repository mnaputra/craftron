package io.github.mnaputra.craftron.bench;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.mnaputra.craftron.bench.EncoderSession.Push;
import io.github.mnaputra.craftron.bench.EncoderSession.Settings;
import io.github.mnaputra.craftron.bench.ProcessUsage.CpuSnapshot;
import io.github.mnaputra.craftron.bench.ViewerLink.Pull;
import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import org.cef.browser.CraftronOsrBrowser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Milestone 6 benchmark: streams a whole Chromium page to a second process and measures what that costs. See
 * {@code docs/M6_PHASE_6A_REPORT.md} for how to run it and what the numbers mean.
 */
public final class StreamBenchMain {
    private static final String YOUTUBE = "https://www.youtube.com/watch?v=aqz-KE-bpKQ";
    private static final Set<String> STAGES = Set.of("paths", "pulls", "streams", "audio", "drops", "endurance");
    private static final int WARM_UP_SECONDS = 4;
    /** Long enough for an advertisement before the video. */
    private static final int MAX_PLAYER_WAIT_SECONDS = 60;
    private static final int PUSH_ROUNDS = 3;
    private static final int PLAYOUT_DELAY_MS = 100;
    private static final double DROPPED_SHARE = 0.2;

    /**
     * @param directory for the report, browser profiles, and the recorded clip
     * @param bundle    where Chromium is or will be installed
     * @param seconds   length of each measurement
     * @param endurance length of the endurance run in seconds
     * @param youtube   address of a video, or {@code null}
     * @param pull      how the viewer gets decoded pictures out of Chromium, or {@code null} for the cheapest way
     * @param stages    what to run
     */
    private record Options(Path directory, Path bundle, int seconds, int endurance, String youtube, Pull pull, Set<String> stages) {
        static Options parse(String[] args) {
            Path directory = Path.of("craftron-bench");
            Path bundle = null;
            int seconds = 12;
            int endurance = 300;
            Pull pull = null;
            String youtube = null;
            Set<String> stages = STAGES;
            for (String arg : args) {
                String[] parts = arg.split("=", 2);
                String value = parts.length > 1 ? parts[1] : "";
                switch (parts[0]) {
                    case "--dir" -> directory = Path.of(value);
                    case "--chromium" -> bundle = Path.of(value);
                    case "--seconds" -> seconds = Integer.parseInt(value);
                    case "--endurance" -> endurance = Integer.parseInt(value);
                    case "--youtube" -> youtube = value.isEmpty() ? YOUTUBE : value;
                    case "--pull" -> pull = Pull.valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_'));
                    case "--only" -> stages = Set.of(value.split(","));
                    default -> throw new IllegalArgumentException("Unknown option " + arg
                            + ". Options: --dir=<directory> --chromium=<jcef-bundle of the mod> --seconds=<n> --endurance=<seconds> --youtube[=<address>]"
                            + " --only=paths,pulls,streams,audio,drops,endurance --pull=" + List.of(Pull.values()));
                }
            }
            directory = directory.toAbsolutePath();
            if (!STAGES.containsAll(stages)) {
                throw new IllegalArgumentException("--only knows " + STAGES);
            }
            if (bundle == null) {
                bundle = directory.resolve("jcef-bundle");
            } else if (!Files.exists(bundle.resolve("install.lock"))) {
                throw new IllegalArgumentException("There is no Chromium in " + bundle
                        + ". Leave out --chromium to download it to " + directory);
            }
            bundle = bundle.toAbsolutePath();
            return new Options(directory, bundle, seconds, endurance, youtube, pull, stages);
        }
    }

    /** CPU in cores, in total and by process. */
    private record Load(double total, double java, Map<Long, Double> chromium, double paints, double encoded) {
        /**
         * What the encoder page's process uses: the one that has more to do than before. Chromium keeps an empty process
         * ready for the next page, so it need not be a new one.
         */
        double encoderPage(Load before) {
            return chromium.entrySet().stream()
                    .mapToDouble(process -> process.getValue() - before.chromium.getOrDefault(process.getKey(), 0.0))
                    .max().orElse(0);
        }
    }

    private final Options options;
    private final BenchChromium chromium;
    private final LoopbackServer server;
    private final LoopbackServer otherOrigin;
    private final Report report;
    private final long epochNanos = System.nanoTime();
    private byte[] clip;
    /** {@code null} if there is none or it did not play. */
    private String youtube;
    private Push push = Push.WEBSOCKET_I420;
    private Pull pull = Pull.SOCKET_I420;

    private StreamBenchMain(Options options, BenchChromium chromium, LoopbackServer server, LoopbackServer otherOrigin) {
        this.options = options;
        this.youtube = options.youtube;
        this.chromium = chromium;
        this.server = server;
        this.otherOrigin = otherOrigin;
        this.report = new Report(chromium.version());
    }

    public static void main(String[] args) throws Exception {
        Options options = Options.parse(args);
        Files.createDirectories(options.directory);
        int status = 0;
        try (LoopbackServer server = new LoopbackServer();
             LoopbackServer otherOrigin = new LoopbackServer();
             BenchChromium chromium = new BenchChromium(options.bundle, options.directory.resolve("host-profile"))) {
            StreamBenchMain bench = new StreamBenchMain(options, chromium, server, otherOrigin);
            try {
                bench.run();
            } finally {
                Path file = options.directory.resolve("report.md");
                Files.writeString(file, bench.report.toMarkdown());
                System.out.println("\n" + bench.report.toMarkdown() + "\nSaved as " + file);
            }
        } catch (Exception e) {
            e.printStackTrace();
            status = 1;
        }
        System.exit(status); // JCEF leaves threads behind
    }

    private void run() throws Exception {
        serveSourcePages();
        report.blankPage(probeBlankPage());
        if (options.stages.contains("paths")) {
            comparePushPaths();
        }
        report.pushPath(push.label);
        if (options.stages.contains("pulls")) {
            for (Pull way : Pull.values()) {
                measureStream("video", Settings.p720(30), way);
            }
        }
        pull = options.pull != null ? options.pull : pull;
        report.pullPath(pull.label);
        if (options.stages.contains("streams")) {
            measureStreams();
        }
        if (options.stages.contains("audio")) {
            checkAudioCapture();
        }
        if (options.stages.contains("drops")) {
            compareDropPolicies();
        }
        if (options.stages.contains("endurance")) {
            runEndurance();
        }
    }

    private void serveSourcePages() throws IOException {
        Path clipFile = options.directory.resolve("clip.webm");
        clip = Files.exists(clipFile) ? Files.readAllBytes(clipFile) : null;
        server.route("video", request -> LoopbackServer.Response.ok("text/html", LoopbackServer.resource("video.html")));
        server.route("article", request -> LoopbackServer.Response.ok("text/html", LoopbackServer.resource("article.html")));
        server.route("clip", request -> {
            if (request.method().equals("POST")) {
                clip = request.body();
                Files.write(clipFile, clip);
                return LoopbackServer.Response.status(204);
            }
            if (clip == null) {
                return LoopbackServer.Response.status(404);
            }
            return request.method().equals("HEAD")
                    ? LoopbackServer.Response.status(200)
                    : LoopbackServer.media(request, clip, Map.of());
        });
        server.route("redirect", request -> new LoopbackServer.Response(
                302, "text/plain", new byte[0], Map.of("Location", otherOrigin.url("127.0.0.1", "clip"))));
        otherOrigin.route("clip", request -> LoopbackServer.media(request, clip, Map.of()));
        otherOrigin.route("clip-cors", request ->
                LoopbackServer.media(request, clip, Map.of("Access-Control-Allow-Origin", "*")));
    }

    /** @return whether scripts on {@code about:blank} could encode and decode */
    private boolean probeBlankPage() throws Exception {
        CompletableFuture<String> answer = new CompletableFuture<>();
        CraftronOsrBrowser page = chromium.open("about:blank", 64, 64, 1, new BrowserFrameBuffer(64, 64), answer::complete);
        while (!answer.isDone()) {
            Thread.sleep(200);
            page.executeJavaScript("craftronQuery({request:String('VideoEncoder' in window),onSuccess(){},onFailure(){}})", "craftron://bench", 0);
        }
        chromium.close(page);
        return answer.get().equals("true");
    }

    private static void log(String format, Object... values) {
        System.out.printf(Locale.ROOT, format + "%n", values);
    }

    /** @param path one of our own pages, or a whole address */
    private SourcePage openSource(String path, Settings settings) throws Exception {
        boolean external = path.startsWith("http");
        String url = external ? path : server.url("localhost", path);
        SourcePage source = new SourcePage(chromium, url, settings.width(), settings.height(), settings.fps(), epochNanos);
        if (external) {
            awaitPlayer(source);
        } else {
            source.ready().get(60, TimeUnit.SECONDS);
        }
        Thread.sleep(1500);
        return source;
    }

    private static final String PLAYER_SCRIPT = """
            (function(){const v=document.querySelector('video');if(!v||!window.craftronQuery)return;if(v.paused)v.play().catch(()=>{});
            const state={time:v.currentTime,width:v.videoWidth,height:v.videoHeight,ad:!!document.querySelector('.ad-showing')};
            craftronQuery({request:'page:player '+JSON.stringify(state),onSuccess(){},onFailure(){}});})();
            """;

    private static void awaitPlayer(SourcePage source) throws Exception {
        for (int second = 0; second < MAX_PLAYER_WAIT_SECONDS; second++) {
            Thread.sleep(1000);
            source.run(PLAYER_SCRIPT);
            JsonObject player = player(source);
            if (player != null && player.get("time").getAsDouble() > 3 && !player.get("ad").getAsBoolean()) {
                return;
            }
        }
        source.close();
        throw new TimeoutException("The video did not start");
    }

    private static JsonObject player(SourcePage source) {
        return source.player.isEmpty() ? null : JsonParser.parseString(source.player).getAsJsonObject();
    }

    private EncoderSession openEncoder(Settings settings, Push path, Consumer<StreamPacket> sink) throws Exception {
        return new EncoderSession(chromium, server, settings, path, false, epochNanos, sink);
    }

    /** @param viewer started process that is not part of the host, or -1 */
    private Load measure(SourcePage source, EncoderSession encoder, long viewer) throws Exception {
        long paints = source.paints.get();
        long encoded = encoder == null ? 0 : encoder.encodedFrames.get();
        ProcessHandle self = ProcessHandle.current();
        CpuSnapshot start = ProcessUsage.cpu(self, viewer);
        Thread.sleep(options.seconds * 1000L);
        CpuSnapshot end = ProcessUsage.cpu(self, viewer);
        double seconds = (end.nanos() - start.nanos()) / 1e9;
        Map<Long, Double> chromiumLoad = new HashMap<>();
        end.cpu().keySet().stream().filter(pid -> pid != self.pid())
                .forEach(pid -> chromiumLoad.put(pid, end.coresSince(start, pid)));
        return new Load(end.coresSince(start), end.coresSince(start, self.pid()), chromiumLoad,
                (source.paints.get() - paints) / seconds,
                encoder == null ? 0 : (encoder.encodedFrames.get() - encoded) / seconds);
    }

    /** CPU use differs between runs by a tenth of a core, so paths that are close to each other are measured again. */
    private void comparePushPaths() throws Exception {
        Settings settings = Settings.p720(30);
        Map<Push, List<Report.PushRun>> runs = new EnumMap<>(Push.class);
        List<Push> paths = List.of(Push.values());
        try (SourcePage source = openSource("video", settings)) {
            for (int round = 0; round < PUSH_ROUNDS; round++) {
                Load base = measure(source, null, -1);
                for (Push path : paths) {
                    runs.computeIfAbsent(path, key -> new ArrayList<>()).add(measurePush(source, settings, path, base));
                }
                double cheapest = runs.values().stream().mapToDouble(Report::medianPerFrame).min().orElseThrow();
                paths = runs.keySet().stream().filter(path -> Report.medianPerFrame(runs.get(path)) < cheapest * 1.6).toList();
            }
        }
        double cheapest = runs.values().stream().mapToDouble(Report::medianPerFrame).min().orElseThrow();
        // The WebSocket is open anyway, to bring the video back, so it is only given up for a real difference
        push = Report.medianPerFrame(runs.get(Push.WEBSOCKET_I420)) <= cheapest * 1.15
                ? Push.WEBSOCKET_I420
                : runs.keySet().stream().min(Comparator.comparingDouble(path -> Report.medianPerFrame(runs.get(path)))).orElseThrow();
        runs.forEach((path, results) -> report.push(path.label, results));
    }

    private Report.PushRun measurePush(SourcePage source, Settings settings, Push path, Load base) throws Exception {
        try (EncoderSession encoder = new EncoderSession(
                chromium, server, settings, path, path == Push.WEBSOCKET_BGRA, epochNanos, packet -> { })) {
            if (path == Push.WEBSOCKET_BGRA) {
                report.capabilities(encoder.capabilities());
            }
            source.attach(encoder, null);
            Thread.sleep(WARM_UP_SECONDS * 1000L);
            encoder.encodeLatencyMs.clear();
            encoder.prepareMs.clear();
            Load load = measure(source, encoder, -1);
            source.detach();
            double extra = load.total - base.total;
            log("%-26s extra %.2f cores (%.2f -> %.2f), %.1f of %.1f frames/s, latency %.0f ms %s", path.label, extra,
                    base.total, load.total, load.encoded, load.paints, encoder.encodeLatencyMs.percentile(0.5),
                    encoder.error() == null ? "" : encoder.error());
            return new Report.PushRun(extra, load.java - base.java, load.encoderPage(base), load.encoded,
                    encoder.prepareMs.percentile(0.5), encoder.encodeLatencyMs.percentile(0.5),
                    encoder.encodeLatencyMs.percentile(0.95), encoder.error());
        } finally {
            Thread.sleep(1000);
        }
    }

    private void skipYoutube() {
        youtube = null;
        log("YouTube does not play here");
        report.note("YouTube did not play on this computer, so it is missing from the measurements.");
    }

    private void measureStreams() throws Exception {
        List<String> pages = new ArrayList<>(List.of("video", "article", "article?idle"));
        if (youtube != null) {
            pages.addFirst(youtube);
        }
        for (Settings settings : List.of(Settings.p720(30), Settings.p480(30))) {
            for (String page : pages) {
                if (page.startsWith("http") && youtube == null) {
                    continue; // Did not play the first time
                }
                measureStream(page, settings, pull);
            }
        }
        measureStream("video", Settings.p720(30).withLayers(2), pull);
        measureStream("video", Settings.p720(20), pull);
    }

    private void measureStream(String page, Settings settings, Pull pull) throws Exception {
        String name = page.equals(youtube) ? "YouTube" : page;
        SourcePage opened;
        try {
            opened = openSource(page, settings);
        } catch (TimeoutException | ExecutionException e) {
            if (!page.equals(youtube)) {
                throw e;
            }
            skipYoutube();
            return;
        }
        try (SourcePage source = opened) {
            Load base = measure(source, null, -1);
            ViewerLink[] link = new ViewerLink[1];
            try (EncoderSession encoder = openEncoder(settings, push, packet -> link[0].offer(packet));
                 ViewerLink viewer = new ViewerLink(options.directory, options.bundle, settings, pull, PLAYOUT_DELAY_MS,
                         new FrameDropper(FrameDropper.Policy.NONE, 0, new SplittableRandom(1)), source, epochNanos,
                         encoder::requestKeyframe)) {
                link[0] = viewer;
                source.attach(encoder, viewer::offer);
                Thread.sleep(WARM_UP_SECONDS * 1000L);
                viewer.latencyMs.clear();
                viewer.gapsMs.clear();
                encoder.encodeLatencyMs.clear();
                long bytes = encoder.encodedBytes.get();
                int shown = viewer.shown.get();
                CpuSnapshot viewerStart = ProcessUsage.cpu(viewer.process(), -1);
                Load load = measure(source, encoder, viewer.process().pid());
                CpuSnapshot viewerEnd = ProcessUsage.cpu(viewer.process(), -1);
                double seconds = (viewerEnd.nanos() - viewerStart.nanos()) / 1e9;
                double kbps = (encoder.encodedBytes.get() - bytes) * 8 / 1000.0 / seconds;
                double shownRate = (viewer.shown.get() - shown) / seconds;
                double viewerJava = viewerEnd.coresSince(viewerStart, viewer.process().pid());
                double viewerTotal = viewerEnd.coresSince(viewerStart);
                source.detach();
                Memory memory = Memory.of(ProcessUsage.memory(viewerEnd));
                Double skew = page.equals("video") ? audioSkewMs(source, viewer) : null;
                log("%-13s %s %-20s host +%.2f cores (%.2f -> %.2f) | %.1f encoded/s %.1f shown/s %.0f kbit/s | latency %.0f / %.0f ms"
                                + " | viewer %.2f cores, page %.0f MB, all of Chromium %.0f MB | color %.1f | sound %s, late %s, skew %.0f ms (clip %d) %s %s",
                        name, settings, pull.label, load.total - base.total, base.total, load.total, load.encoded, shownRate,
                        kbps, viewer.latencyMs.percentile(0.5), viewer.latencyMs.percentile(0.95), viewerTotal,
                        memory.page, memory.chromium, viewer.colorDifference.mean(), source.audioState,
                        viewer.stats.get("audioLate"), skew, source.clipShiftMs, viewer.stats.get("lastError"), encoder.error());
                report.stream(new Report.Stream(name, settings.toString(), pull.label, load.total - base.total,
                        load.java - base.java, load.encoderPage(base), load.paints, load.encoded, shownRate, kbps,
                        viewer.latencyMs.percentile(0.5), viewer.latencyMs.percentile(0.95), viewer.gapsMs.percentile(1),
                        viewerTotal, viewerJava, memory.page, memory.chromium, viewer.colorDifference.mean(),
                        source.audioState, skew));
            }
        }
        Thread.sleep(1000);
    }

    /** Private memory in megabytes of the decoder page alone, and of Chromium with all its processes. */
    private record Memory(double page, double chromium) {
        static Memory of(Map<Long, ProcessUsage.Process> processes) {
            // Chromium keeps an empty renderer in reserve, so the largest one is the page
            double page = processes.values().stream().filter(process -> process.role().equals("renderer"))
                    .mapToDouble(ProcessUsage.Process::megabytes).max().orElse(Double.NaN);
            double all = processes.values().stream().filter(process -> !process.role().equals("java"))
                    .mapToDouble(ProcessUsage.Process::megabytes).sum();
            return new Memory(page, all == 0 ? Double.NaN : all);
        }
    }

    /** @return how much later the viewer has the beeps than the flashes, without the shift inside the clip */
    private static Double audioSkewMs(SourcePage source, ViewerLink viewer) {
        Samples skew = new Samples();
        for (long beep : viewer.beeps) {
            source.flashes.stream().map(flash -> (beep - flash) / 1000.0 - source.clipShiftMs)
                    .filter(difference -> Math.abs(difference) < 500).findFirst().ifPresent(skew::add);
        }
        return skew.count() == 0 ? null : skew.percentile(0.5);
    }

    private void checkAudioCapture() throws Exception {
        if (clip == null) {
            openSource("video", Settings.p480(30)).close(); // Records it
        }
        String other = otherOrigin.url("127.0.0.1", "clip");
        checkAudioCapture("Same origin", "video?src=clip");
        checkAudioCapture("Other origin with CORS", "video?cors&src=" + other + "-cors");
        checkAudioCapture("Other origin without CORS", "video?src=" + other);
        checkAudioCapture("Same origin that redirects to another", "video?src=redirect");
    }

    private void checkAudioCapture(String name, String page) throws Exception {
        try (SourcePage source = openSource(page, Settings.p480(30))) {
            Thread.sleep(3500);
            double peak = 0;
            for (int i = 0; i < 25; i++) { // Longer than the time between two beeps
                Thread.sleep(100);
                peak = Math.max(peak, source.audioPeak);
            }
            log("%-38s %s, %d packets, loudest sample %.2f, format %s",
                    name, source.audioState, source.audioPackets.get(), peak, source.audioFormat);
            report.audio(name, source.audioState, source.audioPackets.get(), peak);
        }
        Thread.sleep(500);
    }

    private void compareDropPolicies() throws Exception {
        try (SourcePage source = openSource("video", Settings.p720(30))) {
            dropFrames(source, "Any delta frame, wait for the next keyframe", 1, FrameDropper.Policy.ANY_DELTA, false);
            dropFrames(source, "Any delta frame, viewer asks for a keyframe", 1, FrameDropper.Policy.ANY_DELTA, true);
            dropFrames(source, "Two temporal layers, only the upper one", 2, FrameDropper.Policy.UPPER_LAYER, true);
        }
    }

    private void dropFrames(SourcePage source, String name, int layers, FrameDropper.Policy policy, boolean ask) throws Exception {
        Settings settings = Settings.p720(30).withLayers(layers);
        ViewerLink[] link = new ViewerLink[1];
        FrameDropper dropper = new FrameDropper(policy, DROPPED_SHARE, new SplittableRandom(1));
        try (EncoderSession encoder = openEncoder(settings, push, packet -> link[0].offer(packet));
             ViewerLink viewer = new ViewerLink(options.directory, options.bundle, settings, pull, PLAYOUT_DELAY_MS, dropper, source,
                     epochNanos, () -> {
                         if (ask) {
                             encoder.requestKeyframe();
                         }
                     })) {
            link[0] = viewer;
            source.attach(encoder, viewer::offer);
            Thread.sleep(WARM_UP_SECONDS * 1000L);
            viewer.gapsMs.clear();
            int shown = viewer.shown.get();
            long bytes = encoder.encodedBytes.get();
            Thread.sleep(options.seconds * 1000L);
            double rate = (viewer.shown.get() - shown) / (double) options.seconds;
            double kbps = (encoder.encodedBytes.get() - bytes) * 8 / 1000.0 / options.seconds;
            source.detach();
            log("%-45s dropped %.0f%%, %.1f shown/s, longest gap %.0f ms, %.0f kbit/s, color %.1f %s", name,
                    dropper.droppedShare() * 100, rate, viewer.gapsMs.percentile(1), kbps, viewer.colorDifference.mean(),
                    encoder.error());
            report.drops(name, dropper.droppedShare(), rate, viewer.gapsMs.percentile(1), kbps, viewer.colorDifference.percentile(1));
        }
    }

    private void runEndurance() throws Exception {
        Settings settings = Settings.p720(30);
        String name = "video";
        SourcePage opened = null;
        if (youtube != null) {
            try {
                opened = openSource(youtube, settings);
                name = "YouTube";
            } catch (TimeoutException e) {
                skipYoutube();
            }
        }
        if (opened == null) {
            opened = openSource("video", settings);
        }
        ViewerLink[] link = new ViewerLink[1];
        try (SourcePage source = opened;
             EncoderSession encoder = openEncoder(settings, push, packet -> link[0].offer(packet));
             ViewerLink viewer = new ViewerLink(options.directory, options.bundle, settings, pull, PLAYOUT_DELAY_MS,
                     new FrameDropper(FrameDropper.Policy.ANY_DELTA, DROPPED_SHARE, new SplittableRandom(1)), source,
                     epochNanos, encoder::requestKeyframe)) {
            link[0] = viewer;
            source.attach(encoder, viewer::offer);
            Thread.sleep(WARM_UP_SECONDS * 1000L);
            viewer.latencyMs.clear();
            viewer.gapsMs.clear();
            int shown = viewer.shown.get();
            long start = System.nanoTime();
            List<double[]> memory = new ArrayList<>();
            double elapsed;
            do {
                CpuSnapshot host = ProcessUsage.cpu(ProcessHandle.current(), viewer.process().pid());
                CpuSnapshot guest = ProcessUsage.cpu(viewer.process(), -1);
                double hostMb = Memory.of(ProcessUsage.memory(host)).chromium;
                double viewerMb = Memory.of(ProcessUsage.memory(guest)).chromium;
                memory.add(new double[] {hostMb, viewerMb});
                elapsed = (System.nanoTime() - start) / 1e9;
                JsonObject stats = viewer.stats;
                log("%4.0f s: Chromium host %.0f MB, viewer %.0f MB | queues: encoder %d, sending %d, decoder %s, playout %s"
                                + " | %d keyframes asked for | latency %.0f ms | errors %s %s", elapsed, hostMb, viewerMb,
                        encoder.maxEncoderQueue, viewer.maxQueued, stats.get("maxDecodeQueue"), stats.get("maxWaiting"),
                        viewer.keyframeRequests.get(), viewer.latencyMs.percentile(0.95), stats.get("errors"), encoder.error());
                if (youtube != null) { // Goes on if the player paused itself
                    source.run(PLAYER_SCRIPT);
                }
                Thread.sleep(Math.min(20_000L, options.endurance * 250L));
            } while (elapsed < options.endurance && viewer.process().isAlive());
            source.detach();
            report.endurance(new Report.Endurance(name, elapsed, viewer.process().isAlive() && encoder.error() == null, memory,
                    encoder.maxEncoderQueue, viewer.maxQueued, viewer.stats.get("maxDecodeQueue").getAsInt(),
                    viewer.stats.get("maxWaiting").getAsInt(), viewer.stats.get("errors").getAsInt(),
                    (viewer.shown.get() - shown) / elapsed, viewer.gapsMs.percentile(1), viewer.keyframeRequests.get(),
                    viewer.latencyMs.percentile(0.95), viewer.colorDifference.percentile(1)));
        }
    }
}

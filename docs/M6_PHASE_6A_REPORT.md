# Milestone 6, Phase 6A — Stream Benchmark Report

**Status:** **PASSED — GO FOR PHASE 6B.** Both Linux and Naufal's Windows 11 laptop (with real YouTube 720p30 playback + 321s endurance) pass every criterion of the gate.
**Branch:** `spike/m6-encode-bench` (merged into `v0.5.2`) · **Gate:** [`M6_MODE_B_SPEC.md`](M6_MODE_B_SPEC.md) §3 · **Windows run:** [`QA_CHECKLIST_M6A.md`](QA_CHECKLIST_M6A.md)

## 1. Recommendation

**GO FOR PHASE 6B (`feat/m6-host-stream` → `v0.6.0`).**

- **Windows 11 QA Laptop (8 logical cores, 16 GB RAM, Chromium 152.0.7977.83, Java 25.0.1, `v0.5.2`):** Real **YouTube `720p30`** streamed at **30.2 FPS** for **55%** extra host CPU (below the 65% target), **132 ms** 95th-percentile capture-to-buffer latency, **49 MB / 139 MB** viewer RAM, **0 decoder errors** across **321 s** with 20% delta-frame drops (`host -30 MB`, `viewer -1 MB`, max queue `5`). Note: hardware encoders reported `VP8 no, H.264 yes`, yet software VP8 + `I420` WebSocket cleared the target cleanly; `480p30` YouTube used only **18%** extra host CPU. *(An earlier interrupted run while PUBG PC was open in the foreground suffered GPU adapter starvation; with PUBG closed, every gate line passed cleanly.)*
- **Linux (4 logical cores, no GPU):** `720p30` used **61–64%** extra host CPU, **47 MB / 112 MB** viewer Chromium memory, **122 ms** 95th-percentile latency, **0 errors** across 301 s with 20% drops.

### Windows Gate Summary (`craftron-stream-bench-0.5.2.jar --youtube`)

| Criterion | Limit | Windows Measured | |
|---|---|---|---|
| Extra CPU of the host | < 100% of a core, target 65% | **55% (YouTube `720p30`)** | **pass** |
| Memory of the decoder page | < 150 MB | **49 MB** | **pass** |
| Memory of the viewer's whole Chromium | < 150 MB | **139 MB** | **pass** |
| Capture to frame buffer, 95th percentile | < 1000 ms | **132 ms** | **pass** |
| 321 s of YouTube, 20% of the delta frames dropped | no crash, no errors | **0 decoder errors** (`longest gap 610 ms`) | **pass** |
| Memory growth, second half against first | < 40 MB | **host -30 MB, viewer -1 MB** | **pass** |
| Longest queue anywhere | bounded, < 30 | **5** (encoder 0, sending 4, decoder 3, playout 5) | **pass** |
| Two temporal layers (`L1T2`), 20% upper-layer drop | smooth fallback | **17.5 shown/s** (vs `2.7` wait / `6.6` ask) | **pass** |

## 2. What was measured

`browser-core/src/bench` is a program of its own. It is compiled and unit tested with every build, but it is not part of the mod JAR and has no Minecraft imports.

```text
Host process                                                      Viewer process
page (CraftronOsrBrowser, 30 FPS)
  | onPaint (BGRA, dirty rectangles)
  | -> I420 in Java, only the changed parts
  | -> WebSocket on 127.0.0.1 -> hidden encoder page (VP8)
  |                                   |
  | sound: SpatialAudioScript -> tap  |
  | -> Opus in the page -> craftronQuery
  +-------------> packets with one clock ---- TCP on this computer ---> KeyframeGate
                                                                        -> hidden decoder page (VP8, Opus, gain, pan)
                                                                        -> I420 over WebSocket -> BGRA
        latency measured here <------- "frame N is in the BrowserFrameBuffer" + thumbnail
```

- **CPU** is the CPU time of the process and all its Chromium processes, in percent of one core. "Extra" is the difference to the same page without streaming.
- **Memory** is private memory, the figure Windows' Task Manager shows.
- **Latency** runs from the start of `onPaint` until the host hears that the picture is in the viewer's `BrowserFrameBuffer`. It includes a deliberate 100 ms in which the viewer evens out arrival times, so that sound and picture stay together.
- **Color difference** compares every shown picture with the original in a 16x9 grid, so damaged or swapped pictures would show up. It says nothing about sharpness, which still needs a pair of eyes.
- **Pages:** a video clip with sound that the program draws and records itself, a scrolling article with pictures, and a page on which someone types. With `--youtube` also a real YouTube page.

## 3. Results on Linux

Cloud machine without a graphics card: Linux, Intel(R) Xeon(R) Processor @ 2.30GHz, 4 logical cores, 13674 MB memory, Chromium 152.0.7977.83, Java 25.0.5.1

WebCodecs on about:blank: no, only on pages served from 127.0.0.1

Encoders in hardware: VP8 no, VP9 no, AV1 no, H.264 no (nor in software)

### Gate (720p30, highest value of all pages)

| Criterion | Limit | Measured | |
|---|---|---|---|
| Extra CPU of the host | < 100% of a core, target 65% | 61% (video) | **pass** |
| Memory of the decoder page | < 150 MB | 47 MB | **pass** |
| Memory of the viewer's whole Chromium | < 150 MB | 112 MB | **pass** |
| Capture to frame buffer, 95th percentile | < 1000 ms | 122 ms | **pass** |
| 301 s of video, 20% of the delta frames dropped | no crash, no errors | 0 decoder errors | **pass** |
| Memory growth, second half against first | < 40 MB | host -25 MB, viewer +2 MB | **pass** |
| Longest queue anywhere | bounded, < 30 | 5 (encoder 0, sending 4, decoder 1, playout 5) | **pass** |
| Recovery from dropped frames | next keyframe (2 s) | longest gap 665 ms, 9.4 frames/s shown, 605 keyframes asked for | **pass** |

### Java to the encoder page, 720p30 video

CPU in percent of one core, on top of the page itself. Where paths are close: median of three runs, and their range.

| Path | Extra CPU | Java | Encoder page | Rest of Chromium | Frames/s | CPU per frame | On the paint thread | Capture to VP8 (median / 95%) | |
|---|---|---|---|---|---|---|---|---|---|
| WebSocket, BGRA | 53% (50-57) | 1% | 47% | 5% | 29.0 | 18.3 ms | 0.3 ms | 8 / 22 ms |  |
| WebSocket, I420 | 53% (48-61) | 6% | 45% | 2% | 29.1 | 18.2 ms | 1.8 ms | 7 / 20 ms |  |
| HTTP stream, I420 | 62% (57-63) | 8% | 52% | 2% | 29.2 | 21.2 ms | 1.9 ms | 6 / 25 ms |  |
| CEF scheme handler, I420 | 126% | 26% | 99% | 0% | 29.1 | 43.3 ms | 1.8 ms | 17 / 45 ms |  |
| DevTools (base64), I420 | 102% | 49% | 52% | 1% | 16.3 | 62.6 ms | 1.9 ms | 46 / 96 ms |  |

### Whole stream (to the encoder by WebSocket, I420, from the decoder by WebSocket, I420 unless noted)

#### Host

| Page | Quality | Extra CPU | Java | Encoder page | Painted/s | Encoded/s | kbit/s |
|---|---|---|---|---|---|---|---|
| video | 720p30 | 64% | 9% | 52% | 29.1 | 29.1 | 1627 |
| video | 720p30 | 60% | 3% | 53% | 29.0 | 29.0 | 1616 |
| video | 720p30 | 52% | 8% | 39% | 29.1 | 29.1 | 1615 |
| video | 720p30 | 61% | 9% | 49% | 29.1 | 29.1 | 1621 |
| video | 720p30 | 50% | 8% | 40% | 29.1 | 29.1 | 1630 |
| article | 720p30 | 30% | 5% | 25% | 22.5 | 22.5 | 1081 |
| article?idle | 720p30 | 10% | 2% | 7% | 6.7 | 6.7 | 396 |
| video | 480p30 | 21% | 5% | 14% | 29.1 | 29.2 | 862 |
| article | 480p30 | 8% | 2% | 7% | 22.6 | 22.6 | 631 |
| article?idle | 480p30 | 5% | 1% | 3% | 6.7 | 6.7 | 203 |
| video | 720p30, 2 layers | 64% | 9% | 50% | 29.1 | 29.0 | 1444 |
| video | 720p20 | 42% | 5% | 36% | 19.4 | 19.4 | 1605 |

#### Viewer

| Page | Quality | Way back to Java | CPU | of it Java | Shown/s | Latency (median / 95%) | Longest gap | Decoder page | All of Chromium | Color difference (0-255) | Sound | Sound after picture |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| video | 720p30 | off-screen paint | 36% | 9% | 29.1 | 112 / 122 ms | 268 ms | 499 MB | 582 MB | 0.5 | tapped | +31 ms |
| video | 720p30 | HTTP POST, BGRA | 68% | 21% | 29.0 | 122 / 128 ms | 264 ms | 140 MB | 211 MB | 0.5 | tapped | +34 ms |
| video | 720p30 | HTTP POST, I420 | 56% | 25% | 29.1 | 118 / 121 ms | 265 ms | 49 MB | 117 MB | 0.5 | tapped | +28 ms |
| video | 720p30 | WebSocket, I420 | 44% | 24% | 29.1 | 116 / 121 ms | 263 ms | 47 MB | 112 MB | 0.5 | tapped | +26 ms |
| video | 720p30 | WebSocket, I420 | 42% | 23% | 29.1 | 115 / 119 ms | 252 ms | 46 MB | 110 MB | 0.5 | tapped | +26 ms |
| article | 720p30 | WebSocket, I420 | 29% | 18% | 22.7 | 113 / 122 ms | 1041 ms | 32 MB | 97 MB | 0.4 | none |  |
| article?idle | 720p30 | WebSocket, I420 | 11% | 7% | 6.7 | 114 / 116 ms | 153 ms | 24 MB | 88 MB | 1.1 | none |  |
| video | 480p30 | WebSocket, I420 | 20% | 10% | 29.1 | 107 / 108 ms | 280 ms | 34 MB | 99 MB | 0.7 | tapped | +24 ms |
| article | 480p30 | WebSocket, I420 | 14% | 8% | 22.8 | 106 / 107 ms | 1034 ms | 22 MB | 86 MB | 0.6 | none |  |
| article?idle | 480p30 | WebSocket, I420 | 6% | 3% | 6.7 | 107 / 108 ms | 153 ms | 17 MB | 82 MB | 1.5 | none |  |
| video | 720p30, 2 layers | WebSocket, I420 | 43% | 24% | 29.1 | 115 / 121 ms | 269 ms | 43 MB | 107 MB | 0.5 | tapped | +32 ms |
| video | 720p20 | WebSocket, I420 | 32% | 17% | 19.4 | 116 / 121 ms | 263 ms | 43 MB | 107 MB | 0.4 | tapped | +40 ms |

### Capturing sound

| Media | Result | Opus packets | Loudest sample |
|---|---|---|---|
| Same origin | tapped | 339 | 0.75 |
| Other origin with CORS | tapped | 339 | 0.75 |
| Other origin without CORS | blocked | 0 | 0.00 |
| Same origin that redirects to another | silenced | 339 | 0.00 |

### Dropping 20% of the frames on the way, 720p30 video

| What is dropped | Share | Shown/s | Longest gap | kbit/s | Worst color difference |
|---|---|---|---|---|---|
| Any delta frame, wait for the next keyframe | 21% | 2.7 | 1968 ms | 1635 | 0.9 |
| Any delta frame, viewer asks for a keyframe | 21% | 8.6 | 638 ms | 1557 | 1.0 |
| Two temporal layers, only the upper one | 20% | 23.0 | 341 ms | 1433 | 1.3 |

Reading the tables:

- The gate counts the setup that is used for the pages, with one layer: 61%. The highest value in the table is 64%, for two layers and for painting in the viewer. That is just below the target of 65%.
- CPU use of the same setup differs by up to a tenth of a core between runs, so smaller differences mean nothing.
- "Longest gap" of about 260 ms is the clip starting over, and about 1 s is the article's own pause between scrolling. Neither comes from streaming.
- The first four rows of both stream tables compare ways to get decoded pictures out of the viewer's Chromium. The host does the same in all of them.
- Sound arrives 24-40 ms after the picture. The measurement itself is only as exact as one frame (33 ms).
- With frames dropped at random, the picture is correct whenever it moves, but it moves only 9 times per second. See item 4 below.

### Not measured here

- **Windows.** The gate asks for Naufal's laptop as well. This includes everything a graphics card changes: hardware encoders, painting, and memory in the GPU process.
- **YouTube.** The machine used here cannot reach YouTube's video servers. The clip above takes its place: 1280x720 at 30 FPS, full screen, with a new scene every 4 s.
- **A real network.** Both processes run on one computer.

## 4. What this means for Phase 6B

1. **Push frames as I420 over a WebSocket on 127.0.0.1.** The CEF scheme handler costs more than twice as much, because JCEF hands over the data in small pieces, and DevTools needs base64 and does not keep up with 30 FPS. JCEF offers no shared memory. An HTTP stream is no cheaper than a WebSocket and needs a second connection. BGRA and I420 cost the same CPU, but I420 moves 41 instead of 111 MB per second.
2. **`about:blank` does not work** for the hidden pages, contrary to spec §3: WebCodecs only exists in secure contexts. Pages served from `http://127.0.0.1:<port>/<random token>/` are secure contexts. The token matters because any web page can reach local ports.
3. **The viewer page should not paint.** Reading decoded pictures through `onPaint` needs the least CPU, but without a graphics card Chromium then keeps up to 128 full pictures (450 MB). Sending them back over the WebSocket stays below the limit. That was measured with one screen; memory for several screens in one page is still to be measured. Buffers must be reused there, but not with HTTP requests, where the page once grew beyond 1.5 GB.
4. **Encode VP8 with two temporal layers (`L1T2`)** and let the relay drop frames of the upper layer first. The spec's ring buffer that jumps to the next keyframe is still needed as a second step, but alone it turns 20% loss into a slideshow. `KeyframeGate` tells harmless from harmful gaps by a counter in each packet.
5. **Let viewers ask for a keyframe** instead of waiting up to 2 s, limited to one request per 500 ms for all viewers of a screen together.
6. **Sound leaves the page through `craftronQuery`**, not through a socket: a site's content security policy may forbid connections. Opus is small enough for that.
7. **`captureStream()` finds media without CORS reliably.** It throws a `SecurityError` for exactly the media Web Audio would silence, also after redirects, and does not touch playback. Ask only once the media has loaded (`readyState >= 2`), because before that it refuses nothing. `SpatialAudioScript` compares addresses only and misses redirects, so such media is silent today, also without streaming. That is a separate bug.
8. **Sound made by a page itself with Web Audio** (many browser games) is not in any `<video>` or `<audio>` element, so this tap does not hear it. Phase 6B should decide whether to tap `AudioContext.destination` too.
9. **A page at rest still costs bandwidth** because of the keyframe every 2 s. With item 5, keyframes on request and a longer interval would do.

## 5. Running it

On Linux, with JDK 25 and a display:

```bash
./gradlew :browser-core:streamBench
```

As one file for computers without the source code, `browser-core/build/stream-bench/craftron-stream-bench-<version>.jar`:

```bash
./gradlew :browser-core:streamBenchJar
```

`--only=paths,pulls,streams,audio,drops,endurance` runs parts, `--seconds=<n>` sets the length of each measurement, `--endurance=<seconds>` that of the endurance run. Extra Chromium switches go into the environment variable `CRAFTRON_BENCH_CHROMIUM_SWITCHES`; as root on Linux, that is `--no-sandbox --no-first-run`. Results are written to `craftron-bench/report.md`.

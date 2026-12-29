# Milestone 6 Specification — Mode B: True Single-Browser Host-Streamed Video & Audio (`v0.6.0`)

**Status:** Finalized Architecture & Execution Plan (Phase 6A Benchmark Spike → Phase 6B Full Implementation)  
**Prerequisite:** Milestone 5 (`v0.5.0` / `v0.5.1`) QA signed off  
**Authors:** Antigravity (Lead Architect), Naufal (`mnaputra`, Product Owner & QA Lead), with Chromium/JCEF feasibility measurements verified on JCEF `152.0.6`.

---

## 1. Strategic Why: What Makes Craftron Mode B Unmatched

Most Minecraft Chromium mods (WebDisplays, MCEF forks, etc.) run **separate independent browsers on every client** and only sync the URL:
- Every player gets **different pre-roll/mid-roll ads** and drifts out of sync.
- Live interactive web apps (shared whiteboards, collaborative dashboards, browser games, Spotify/Twitch queues, authenticated watch parties) **do not actually share state**.
- Every viewer pays full YouTube DOM + video decode CPU/RAM overhead even when standing passively in front of a screen.

Craftron **Mode B** pairs with our existing **Mode A (`v0.4.x`)**, **Spatial Stereo Audio (`v0.3.x`)**, and **Curved/Corner Screens (`v0.5.x`)** to create a hybrid architecture:
1. **True Single-Browser Synchronization:** One authoritative Chromium instance renders the entire page (video, ads, Canvas/WebGL, live clicks, scrolling, forms). Every viewer sees the **exact same pixels and audio**.
2. **Real Multi-User Interactive Control:** Because only one browser exists, authorized viewers' raw `(u, v)` clicks, wheel scrolls, and keyboard input safely drive the live page (with server-side reach/permission checks and `"Controlled by <player>"` attribution).
3. **Zero-Ad-Desync & Zero-Account-Leak Safety:** Host sessions always run in an **ephemeral blank `CefRequestContext`** (never exposing the host player's personal Google/YouTube cookies or subscriptions).
4. **Resilient Hybrid Failover (`Mode B` ↔ `Mode A`):** Mode B continuously shadows Mode A's `(url, mediaTime, playing, scroll)` state. If the host disconnects, crashes, or stalls, the server seamlessly promotes another player or degrades cleanly back to Mode A — viewers never get stuck on a dead screen.
5. **Works Everywhere M5 Works:** Because `ViewerStreamSurface` implements [`BrowserSurface`](../browser-core/src/main/java/io/github/mnaputra/craftron/browser/BrowserSurface.java) and writes into `BrowserFrameBuffer` + spatial WebAudio, **curved corners, 45° slants, 2×2 pillars, fine-pitch LED grids, and directional stereo panning work out of the box** for streamed screens.

---

## 2. Hard Verified Constraints (Non-Negotiable)

These boundaries were verified directly against `me.friwi:jcef-api:152.0.6`, native `libjcef`, Minecraft `26.4.1`, and `CraftronOsrBrowser`:
1. **No `CefAudioHandler`:** Neither `jcef-api:152.0.6` nor native `libjcef` exposes `GetAudioHandler`. Do **not** fork JCEF or pass `--enable-media-stream` (which leaks system microphone/OS audio to arbitrary websites).
   - **Audio path:** Tap the page's `<video>`/`<audio>` elements in JS via WebAudio `MediaElementAudioSourceNode -> MediaStreamDestination` (building on `SpatialAudioScript`) and encode via WebCodecs `AudioEncoder` (Opus 48 kHz stereo) or `MediaRecorder` audio-only Opus chunks.
   - **CORS rule:** Cross-origin `<video>`/`<audio>` without CORS cannot be captured by WebAudio (`SpatialAudioScript` invariant §3.8). Detect blocked capture cleanly, stream video-only rather than breaking audio locally, and display a clear `"Audio unavailable (cross-origin CORS)"` notice on viewers.
2. **No Bundled Native FFmpeg:** Bundling FFmpeg natives adds ~23–26 MB per OS (~10x our 1.8 MB JAR). Chromium already bundles **VP8, VP9, AV1, Opus, and WebCodecs** with zero extra dependencies.
3. **Never Stream Video Over Minecraft's Main TCP Channel:** MC's Netty channel enforces **32 KB C2S / 1 MB S2C** and shares TCP head-of-line ordering with chunk/movement packets.
   - **Transport rule:** Mode B MUST use a **dedicated secondary TCP stream relay port** (`streamRelayPort`, default `25575`, configurable in `config/craftron-server.json`) authenticated via short-lived tokens issued over Minecraft's handshake channel. Slow viewers drop stale non-keyframe deltas at the relay server without stalling gameplay or the host.
4. **Strict 4-Module Boundary (`AGENTS.md`):**
   - `browser-core/` contains **zero** Minecraft imports (`net.minecraft.*`, Fabric, NeoForge).
   - `common/` contains all Minecraft server/client/relay orchestration with zero loader-specific imports.
   - `fabric/` and `neoforge/` only wire server lifecycle start/stop hooks and `CraftronNetwork` registration.

---

## 3. Execution Plan: Two-Phase Delivery

### Phase 6A — Pre-Requisite Whole-Page Benchmark Spike (NO Release)
**Target Branch:** `spike/m6-encode-bench` (branched from `develop`, merged or archived as benchmark report + reusable `browser-core` primitives only after passing Go/No-Go gate)

Before touching gameplay or networking, prove that **whole-page `onPaint` → VP8 + Opus encode → decode** meets real-world CPU and latency targets on Naufal's Windows laptop as well as Linux headless Chromium:

1. **Spike Harness (`browser-core`):**
   - Standalone benchmark entrypoint/harness in `browser-core` (`StreamBenchMain` / spike test harness) that opens a `CraftronOsrBrowser` on `720p` (`1280x720 @ 30 FPS`) and `480p` (`854x480 @ 30 FPS`) running:
     - Static/interactive page (e.g., scrolling Wikipedia / Google Docs-like canvas)
     - Dynamic video page (YouTube 720p30 playback)
   - **Video Encode Path to Benchmark:**
     - Hook `onPaint` RGBA/BGRA bytes (or dirty-rect-tracked full framebuffer) into a hidden/offscreen Chromium encoder surface (`about:blank` + WebCodecs `VideoEncoder`, codec `vp8`, hardware acceleration `"prefer-hardware"` with software fallback, keyframe every `60` frames / `2s`, bitrate `1.5 Mbps` @ 720p / `800 kbps` @ 480p).
     - Measure the Java → Chromium frame push bottleneck (binary WebSocket / local loopback socket vs `CefBrowser` custom scheme / shared buffer vs CDP binary transfer) — select the lowest-CPU path that avoids base64 overhead!
   - **Audio Encode Path to Benchmark:**
     - Capture `SpatialAudioScript` `MediaStreamDestination` via `MediaStreamTrackProcessor` → WebCodecs `AudioEncoder` (Opus `48000 Hz`, `2 ch`, `64–96 kbps`), matching `timestampUs` with video PTS.
   - **Decode Path to Benchmark:**
     - Feed encoded VP8 + Opus chunks into a separate lightweight `ViewerStreamSurface` (`about:blank` hidden WebCodecs `VideoDecoder` + `AudioDecoder` + WebAudio `GainNode -> StereoPannerNode`) → read decoded frames back into `BrowserFrameBuffer`.

2. **Go / No-Go Acceptance Gate (Measured on Windows Laptop + Linux):**
   - **Host CPU Overhead:** Extra encoding CPU `< 100%` of 1 core at `720p30` (target `<= 65%` on Windows x64). If `720p30` exceeds 1 full core, test whether `480p30` or `720p20` meets the budget before proceeding.
   - **Viewer CPU & RAM:** Lightweight decoder surface must use `< 150 MB` RAM total (amortizable across screens via 1 shared decoder worker page per client!).
   - **End-to-End Latency:** Capture → Encode → Local Loopback → Decode → `BrowserFrameBuffer` `< 1000 ms` (target `250–600 ms`).
   - **Endurance Stability:** 5-minute continuous YouTube 720p playback with zero OOM, zero unbounded queue growth, and automatic keyframe recovery when dropping 20% of intermediate delta frames.

---

### Phase 6B — Full Mode B Implementation (`v0.6.0`) — **READY TO START (Phase 6A Gate PASSED)**
**Target Branch:** `feat/m6-host-stream` (branched from `develop`, targeting `v0.6.0`)

> **Mandatory Phase 6A Empirical Refinements (Measured on Linux & Windows 11 YouTube 720p30 — see [`M6_PHASE_6A_REPORT.md`](M6_PHASE_6A_REPORT.md)):**
> 1. **Secure Local Origin (NEVER `about:blank`):** Chromium disables WebCodecs (`VideoEncoder`/`VideoDecoder`) on `about:blank`. Serve the hidden encoder & decoder worker pages from a per-process loopback HTTP/WebSocket server at `http://127.0.0.1:<port>/<random-token>/` (token-gated so arbitrary web pages cannot connect).
> 2. **I420 over `127.0.0.1` WebSocket Both Ways (NO `onPaint` on Viewer):** Push dirty-rect-updated `I420` from Java → encoder page (`30%` CPU on Windows, ~17 ms encode), and pull decoded `I420` from viewer decoder page → `BrowserFrameBuffer` over WebSocket reusing `ArrayBuffer`s (`49 MB` page / `139 MB` total Chromium on Windows vs `171 MB` on Windows / `582 MB` on Linux with `onPaint`).
> 3. **VP8 `L1T2` (2 Temporal Layers) + Keyframe-on-Request:** Encode VP8 with `scalabilityMode: 'L1T2'` (`17.5–23 FPS` smooth degradation at 20% packet loss vs `2.7 FPS` without layers) + adaptive keyframe requests rate-limited to `>= 500 ms` per screen (allowing longer keyframe intervals when pages are idle).
> 4. **Audio Transport, Clock Sync & Edge Cases:** Send encoded Opus (`48 kHz`, stereo, `96 kbps`) chunks out of the streamed page via `craftronQuery` (CSP-safe), tap `captureStream()` to reject redirected non-CORS audio cleanly (falling back to video-only notice), also decide/tap `AudioContext.destination` when games/apps synthesize WebAudio directly, and align `audio` PTS strictly to the host video epoch so `YouTube` playback never hits late audio discards (`audioLate == 0`).

#### A. Wire Protocol & Dedicated Relay (`browser-core` + `common`)
1. **Binary Stream Frame Format (`browser-core/.../stream/StreamFrameCodec.java`):**
   - Framed TCP stream messages (`int length` + payload) over `StreamRelayServer`:
     - `HELLO` (`role: HOST_INGEST | VIEWER_SUB`, `screenId`, `hostEpoch`, `authToken`, `capabilities`)
     - `DECODER_CONFIG` (`codec`, `codedWidth`, `codedHeight`, `colorSpace`)
     - `VIDEO_CHUNK` (`seq`, `baseIndex`, `ptsUs`, `flags [KEYFRAME]`, `temporalLayerId`, `width`, `height`, `vp8Bytes`)
     - `AUDIO_CHUNK` (`seq`, `ptsUs`, `sampleRate`, `channels`, `opusBytes`)
     - `NEED_KEYFRAME` (viewer → relay → host, rate-limited `>= 500 ms` across all viewers of a screen)
     - `STREAM_STATS` (`bitrateKbps`, `fps`, `encodeMs`, `corsAudioBlocked`)
2. **Server Relay (`common/.../stream/StreamRelayServer.java`):**
   - Pure-Java NIO / Java 25 Virtual-Thread relay socket server bound to `streamRelayPort` (default `25575`, lifecycle tied to `MinecraftServer` start/stop).
   - Authenticates every socket against active `(screenPos, hostEpoch, sessionToken)` issued by `VideotronServer`; rejects/closes unauthorized or stale-epoch connections immediately.
   - **Per-Screen Keyframe Ring Buffer (`KeyframeRingBuffer` + `KeyframeGate`):** Drops upper temporal layer (`layer > 0`) frames first under viewer backpressure before falling back to dropping to the next keyframe — host and fast viewers never stutter.
   - **Global Bandwidth Guard:** Enforces configurable `maxRelayTotalMbps` and `maxHostedScreens` so hosting cannot saturate a small server's upload pipe.

#### B. Control Plane, Host Election & Mode A Hybrid Failover (`common`)
1. **Minecraft Network (`CraftronNetwork.PROTOCOL_VERSION = "5"`):**
   - `SyncStreamSessionPayload` (S2C): assigns `SyncMode` (`MODE_A_SHARED` vs `MODE_B_HOST_STREAM`), `hostUuid`, `hostEpoch`, `relayPort`, `publicHostHint`, `sessionToken`, `streamQuality` (`720p30` / `480p30`), and `controlOwnerName`.
   - `StreamActionPayload` (C2S): viewer requests `REQUEST_MODE_B`, `YIELD_HOST`, or `TAKE_HOST` (permission-checked).
   - `RelayInputPayload` (C2S → server → S2C to Host only): carries raw `(u, v)`, mouse button, wheel delta, or SDL3/AWT key events **ONLY when `mode == MODE_B_HOST_STREAM`**, fenced by `hostEpoch`, throttled by `ActionThrottle`, and permission-checked via `CraftronServerConfig`.
2. **Host Election & Seamless Failover (`HostElection.java` + `VideotronServer.java`):**
   - **Opt-in Policy:** Mode B is enabled per-server in `config/craftron-server.json` (`allowModeBStreaming: false` by default — server owners explicitly enable it and open `streamRelayPort`).
   - **Election:** Eligible host = active tracking player in range, `allowModeB` client cap OK, not game-paused, lowest ping / explicit host priority.
   - **Hybrid Mode A Shadow Sync:** Even while Mode B runs, the Host's `HostStreamSurface` reports Mode A `(url, mediaPlaying, mediaTimeSec, scrollX, scrollY)` every ~2s to `SharedDisplayState`.
   - **Failover Ladder:**
     - If Host upload/CPU stalls -> Host auto-steps down `720p30` → `480p30` (`18%` host CPU on Windows) → `480p15` before yielding.
     - If Host disconnects / closes / crashes / stays ESC-paused > `10s` -> Server increments `hostEpoch`, elects the next eligible tracking player (who spawns a fresh ephemeral host browser at Mode A's exact URL/timestamp/scroll), OR gracefully falls back to `MODE_A_SHARED` (notifying viewers `"Host left — switched to Mode A sync"`).
     - If a viewer's firewall/NAT blocks `streamRelayPort` -> Viewer automatically falls back locally to Mode A for that screen with an informative actionbar message instead of showing a permanent black screen!

#### C. Client Surfaces & Lifecycle Integration (`browser-core` + `common`)
1. **Ephemeral Blank Host Profile (`JcefBrowserEngine`):**
   - Add `createIsolatedHostSurface(String initialUrl, int width, int height)` using an in-memory / blank ephemeral `CefRequestContext` (`CefRequestContext.createContext(null, handler)`) so Mode B hosted pages **never share cookies, logins, or history with the host player's personal profile**.
2. **Host Exemption (`VideotronClientManager`):**
   - While local player is `hostUuid` for a screen at current `hostEpoch`:
     - Exempt that surface from `OFF_SCREEN_PAUSE_DELAY_MS` (looking away keeps the stream alive for viewers!), `BrowserBudget` eviction, and automatic `ESC` media-pause (except when host explicitly pauses or hits server failover timeout).
3. **Shared Viewer Decoder (`ViewerStreamSurface`):**
   - Implements `BrowserSurface`:
     - Routes `sendMouse*` / `sendKeyEvent` / `sendCharTyped` through `RelayInputPayload` to the Host (respecting `hostEpoch` and permissions).
     - Receives VP8/Opus frames from `StreamRelayClient` -> decodes via **one shared per-client hidden `http://127.0.0.1:<port>/<token>/` WebCodecs decoder worker** (`I420` WebSocket pull, NO `onPaint`!) -> writes decoded RGBA into `BrowserFrameBuffer` (`ColorAdjustment` + `DirtyRegion` preserved!) and spatialized WebAudio (`GainNode` + `StereoPannerNode` driven by `SpatialAudioCalculator` on every tick!).
4. **UI & HUD (`VideotronControlScreen` + Overlay):**
   - Mode selector (`Mode A: Independent Browsers` vs `Mode B: Live Host Stream`) when `allowModeBStreaming == true`.
   - Live status pill: `[LIVE • Host: Naufal • 720p30 • 1.4 Mbps • 42ms]`, plus `"Controlled by <Player>"` indicator when another player moves/clicks the shared cursor.
   - `"Take Host"` / `"Yield Host"` button in Remote Control GUI.

#### D. Server Config Additions (`config/craftron-server.json`)
```json
{
  "allowModeBStreaming": false,
  "streamRelayPort": 25575,
  "streamPublicHost": "",
  "maxStreamBitrateKbps": 1800,
  "maxHostedScreens": 4,
  "allowModeBRemoteInput": true
}
```

#### E. Testing & QA Gates
1. **Pure-Java Unit Tests (JUnit 5):**
   - `StreamFrameCodecTest`: roundtrip serialization, bounds/corrupt packet rejection, zero-copy slicing.
   - `KeyframeRingBufferTest`: drop-tail behavior for slow viewers without stalling fast viewers or producer, always resuming on `KEYFRAME`.
   - `HostElectionTest`: `hostEpoch` fencing against stale host packets, disconnect failover to next candidate, fallback to `MODE_A_SHARED` when 0 candidates remain.
   - `CraftronServerConfigTest`: Mode B config defaults, clamping `maxStreamBitrateKbps` / `maxHostedScreens` / port ranges.
2. **Windows Multi-Client QA (`docs/QA_CHECKLIST_M6.md`):**
   - Single-browser YouTube watch party (same ad or zero desync, timestamp identical `< 1s` lag, login/playlist state isolated in ephemeral profile).
   - Interactive web app test (drawing app / live poll / mini-game where Player B clicks and Player A sees exact canvas change immediately).
   - Curved & 90° corner M5 Videotron streaming Mode B with spatial stereo panning.
   - Host disconnect/alt-F4 failover test -> seamless handoff or Mode A recovery.
   - Firewall/blocked-port test -> clean local Mode A fallback notice, zero MC lag spikes.

---

## 4. Future Post-M6 Extension (`v0.7.0` — Companion Headless Server)
Once Mode B's `StreamFrameCodec` and `StreamRelayServer` are proven in `v0.6.0`, `browser-core` can be packaged as a standalone **Companion Server JAR / Docker container** (`java -jar craftron-companion.jar`, using Xvfb on Linux and keeping `PrivateNetworks` SSRF blocking enforced at both Java and network level) so screens keep streaming 24/7 even with zero players nearby — without changing the viewer or relay protocol.

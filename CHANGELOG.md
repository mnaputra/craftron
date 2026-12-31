# Changelog

All notable changes to **Craftron** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project strictly adheres to [Semantic Versioning 2.0.0](https://semver.org/spec/v2.0.0.html) (`MAJOR.MINOR.PATCH`).

---

## [Unreleased]

### Added
- **Phase 7B.1 — Lightweight Synced Cinema Web Player (`SignageUri`, `cinema.html`, `MediaHttpServer`, `CraftronServerConfig`, `CraftronClientConfig`, `SyncRulesPayload`, `VideotronClientManager`):** Added `craftron://cinema/<roomId>[?src=...]` URI support, embedded dark-theater HTML5 + HLS.js + YouTube player at `GET /player/cinema.html` with auto-hiding HUD controls, source switcher, seekbar, clock calibration, codec diagnostics, spatial audio, `enableCinemaPlayer` (server config, synced via `PROTOCOL_VERSION` `6 → 7`), and `cinemaDriftSeekThresholdSec` (client config, default `1.5`, clamped `0.5..10.0`).
- **Phase 7A.4 — Deterministic Server-Clock Synced Video Loop (`MediaHttpServer`, `signage-video.html`, `SignagePlayback`, `VideotronClientManager`, `ServerMediaStore`):** Added `GET /media/clock` (`Cache-Control: no-store`) and embedded `GET /player/signage-video.html` to `MediaHttpServer` for HTTP Range looping MP4/WebM playback synced deterministically to the server clock (`playbackRate` nudge for drift `0.08–0.6s`, seek for `> 0.6s`) without a Host encoder, with full spatial audio, brightness, `BrowserBudget` management, explicit same-origin navigation allowance (`isOwnMediaServerUrl`) so `blockPrivateNetworks: true` never blocks local/LAN signage video, and clear H.264/HEVC codec diagnostics in both the player overlay (`UNSUPPORTED CODEC`) and server logs.
- **Phase 7A.3 — Native Image, GIF & Slideshow Signage Renderer (`SignageUri`, `NativeImageDecoder`, `SignagePlayback`, `SyncRulesPayload`, `VideotronClientManager`):** Added zero-Chromium `craftron://media/<id>` and `craftron://slideshow/<id1>,<id2>,...?sec=<N>` signage URI support (allowed by `NavigationRules`/`UrlSanitizer`/`PageAddresses`, usable in Redstone presets), pure-Java PNG/JPEG/Animated GIF decoding via `ImageIO` with aspect-fit letterboxing, wall-clock-synced slideshows, status cards (including video-pending notice for `MP4`/`WEBM` until Phase 7A.4), shared TTL manifest cache, `BrowserBudget` exemption (0 Chromium instances), and `SyncRulesPayload` media config sync (`PROTOCOL_VERSION` bumped `5 → 6`).
- **Phase 7A.2 — Client Local Disk Cache (`ClientMediaCache`, `ClientMediaManager`, `CraftronClientConfig`):** Added a pure-Java SHA-256 disk cache (`craftron/media-cache/`) with virtual-thread streaming downloads, concurrent request deduplication, manifest fetching, integrity verification, and LRU eviction (`mediaCacheMaxMb`, default `512` MB, clamped `64..8192`).
- **Phase 7A.1 — Server Media Store & HTTP Range Endpoint (`MediaType`, `MediaAsset`, `ByteRange`, `ServerMediaStore`, `MediaHttpServer`, `VideotronMediaServer`, `CraftronServerConfig`):** Added a pure-Java `craftron-media/` disk store with magic-byte MIME validation (`PNG`, `JPEG`, `GIF`, `WEBP`, `MP4`, `WEBM`), SHA-256 hashing, path traversal protection, and per-file/total quotas (`maxMediaFileMb`, `maxTotalMediaMb`), paired with a virtual-thread HTTP/1.1 Range server (`mediaHttpPort`, default `25576`) supporting `206 Partial Content`, `ETag`/`304` (quoted and unquoted), CORS headers, auto-populated missing config keys, and optional Bearer-token `PUT`/`DELETE` admin endpoints.

### Planned
- **Milestone 7 (`0.7.0`):** Synced Cinema Web Player (Phase 7B.2: precision room sync & playlist queue; Phase 7B.3: optional companion web controller). See [docs/M7_MEDIA_AND_CINEMA_ROADMAP.md](docs/M7_MEDIA_AND_CINEMA_ROADMAP.md).

---

## [0.6.6] - 2026-12-31

### Added
- **Milestone 7 Roadmap (`docs/M7_MEDIA_AND_CINEMA_ROADMAP.md`):** Documented the 3-tier display architecture and phased rundown plan for **M7A (Media Signage / Server-Hosted Billboards)** and **M7B (Synced Cinema Web Player)**.
- **Experimental `1080p` / `1440p` & Mode B Quality Selector (`VideotronResolution`, `StreamQuality`, `VideotronControlScreen`, `CraftronServerConfig`, `CraftronClientConfig`):** Added `2560x1440 (1440p Exp)` to Mode A (capped safely at `<= 20 FPS`), added `1080p30 (Exp)` and `1440p30 (Exp)` tiers to Mode B with full step-down ladder (`1440p30 → 1080p30 → 720p30 → 480p30 → 480p15`), raised `maxStreamBitrateKbps` clamp to `8000`, and added a live **Stream Quality** selector button in the Remote GUI when Mode B is active (`StreamActionPayload.Action.SET_QUALITY`).

### Changed
- **Mode B Marked Experimental In-Game & De-emphasized on GitHub (`VideotronControlScreen`, `en_us.json`, `id_id.json`, `README.md`, `README.id.md`):** Labeled Mode B explicitly as `Mode B (Exp.)` / `Mode B (Eksp.)`, added an experimental warning tooltip, hid the `Take Host` button when Mode A is active, switched the active Mode B status badge to amber (`EXP STREAM`), and marked M6 as `Released (Experimental)` in the roadmap while keeping Mode B out of the main Features list.
- **Unpaused Video Playback (`DisplayActivity`, `VideotronClientManager`):** Opening the pause menu (`ESC`) no longer stops video or audio in Mode A or Mode B; playback continues smoothly throttled at `10 FPS`, and Mode B hosts keep sending heartbeats so pausing never triggers failover timeout.

### Fixed
- **Pause Menu Timestamp Rewind (`VideotronClientManager`):** Stop passing `gamePaused = true` to `DisplaySync.tick(...)` now that media keeps playing behind `ESC`, preventing clients from yielding lead and seeking YouTube backward when closing the pause menu.
- **Mode B High-Res Viewer Freeze, Mode A Return & Shutdown Hang (`viewer.html`, `ViewerStreamSurface`, `VideotronClientManager`):** Properly `reset()` WebCodecs `VideoDecoder` and clear queued frames/timers before mid-stream resolution changes, explicitly close the worker WebSocket and WebCodecs/WebAudio contexts on teardown so Chromium exits cleanly without waiting 5 s, and guarantee viewers fall back to Mode A on `"Mode A selected"` relay `Goodbye`.
- **Mode B Over-Eager Step-Down & High-Res Reconfigure Race (`HostStreamPublisher`, `StreamQuality`):** Raise pressure cooldown to `10 s`, require 3 sustained windows (`dropped >= 20%` or `queue >= 3`) before stepping down, reset `fresh`/`inFlight`/I420 buffers atomically on `reconfigure()`, limit `>= 1080p` to `maxInFlight = 1`, and tune experimental high-res tiers to `1080p20 (Exp)` and `1440p15 (Exp)`.
- **Mode B Host & Viewer Click Coordinates (`VideotronClientManager`, `VideotronInteractionManager`):** Project crosshair hover, clicks, and scrolling onto the active Mode B stream viewport (`stream.quality()`) instead of the Mode A controller resolution preset, and clamp incoming host relay coordinates to the active host viewport.
- **Mode B Host Stutter & Viewer Flow (`HostStreamPublisher`, `encoder.html`, `ViewerStreamSurface`, `viewer.html`):** Skip redundant BGRA→I420 conversions while encoder is saturated (`inFlight >= MAX_IN_FLIGHT`), relax `audioInjectLoop` polling to `2500 ms` after audio is tapped, guard `encoder.html` against loopback socket backlog (`bufferedAmount < 524288`), reuse `ViewerStreamSurface` WebSocket send buffer, and coalesce `viewer.html` frame flushing with a bounded 4-frame queue.
- **Mode B Step-Down Relay Disconnect (`StreamRelayServer`):** Keep active host and viewer TCP relay sockets alive when `registerSession` is called again with an unchanged `(hostEpoch, authToken)` during in-place quality step-down (`720p30 → 480p30 → 480p15`), preventing `"New host epoch"` disconnects that froze viewers on the first `720p` frame.

---

## [0.6.5] - 2026-12-29

### Changed
- **Mode B Default Quality (`StreamQuality`, `CraftronServerConfig`, `HostElection`):** Default starting quality to `480p30` (`defaultStreamQuality` in `config/craftron-server.json`, supports `720p30`, `480p30`, `480p15`) to cut host/viewer CPU ~3× on dual-client laptops while preserving higher quality as opt-in.
- **Mode B Automatic Quality Step-Down (`encoder.html`, `HostStreamPublisher`, `VideotronClientManager`):** Report lightweight 2 s encoder performance deltas and automatically send `HOST_STEP_DOWN` on sustained backlog/drops (never stepping below `480p15` into unintended failover).

### Fixed
- **Mode B Keyframe Storm (`HostStreamPublisher`, `ViewerStreamSurface`, `StreamRelayServer`, `encoder.html`):** Enforce a 1.5 s keyframe cooldown across relay/host/viewer, raise periodic VP8 keyframe interval to 3 s, gate startup keyframe requests until both relay and worker WebSocket are ready, and deduplicate `DecoderConfig` broadcasts.
- **Mode B Pixel Loops, Paint Throttling & GC Churn (`StreamI420`, `BrowserFrameBuffer`, `LocalStreamBridge`, `HostStreamPublisher`):** Replace per-byte `ByteBuffer.get/put` loops with bulk `IntBuffer` row operations, add zero-bounce `StreamI420.toBgraInts` → `BrowserFrameBuffer.updateFromBgraInts` (preserving brightness/contrast), throttle host `onPaint` conversion to target stream FPS, and reuse a per-connection WebSocket reassembly buffer to eliminate ~40 MB/s viewer GC churn.
- **Mode B Audio Stutter & IPC Overhead (`viewer.html`, `StreamAudioTapScript`, `HostStreamPublisher`):** Raise viewer jitter buffer delay to 180 ms with `latencyHint: 'playback'`, widen seamless chaining to 600 ms with a 60 ms underrun cushion, tighten decoded I420 backpressure (`posting > 1`), batch 5 Opus packets (~100 ms) with `encodeQueueSize < 16` and tail flush, and silence initial iframe `none` audio state log spam.

---

## [0.6.4] - 2026-12-29

### Fixed
- **Mode B Encoder Auto-Fallback & Deep Diagnostics (`encoder.html`, `viewer.html`, `LocalStreamBridge`, `HostStreamPublisher`, `ViewerStreamSurface`, `StreamRelayServer`):** Automatically step down `VideoEncoder` if frames are accepted/acked for 2.5 s with zero encoded output (`L1T2 auto → L1T2 prefer-software → 1-layer prefer-software no-transfer`), switch `LocalStreamBridge` and `HostPush` to platform daemon threads with 4 MiB loopback socket buffers & 64 KiB chunked writes, wrap `output()` and promise rejections, and emit full encoder/decoder/relay diagnostic telemetry.

---

## [0.6.3] - 2026-12-29

### Fixed
- **Mode B Host HiDPI / Paint Size Scaling (`StreamI420` & `HostStreamPublisher`):** Scale painted host frames into the active stream resolution instead of dropping frames when Windows display scaling (125%/150%) or a resize emits a non-1280×720 buffer, retry initial repaint until the first keyframe is published, and log every stage (`first paint`, `first push`, `first ack`, `first keyframe`, and uncaught errors).

---

## [0.6.2] - 2026-12-29

### Fixed
- **Mode B LAN Relay Resolution (`VideotronClientManager`):** Resolve the relay host from Minecraft's live Netty connection (`InetSocketAddress`) instead of raw `ServerData.ip` string parsing, automatically map same-machine LAN addresses to `127.0.0.1` (bypassing Windows Firewall / IPv6 scope ID failures), retry `127.0.0.1` once for LAN servers, and show a clear chat diagnostic if the relay port is genuinely unreachable.
- **Mode B Opus Audio on 44.1 kHz Devices (`SpatialAudioScript` & `StreamAudioTapScript`):** Prefer a 48 kHz `AudioContext` (with fallback) and configure `AudioEncoder` from actual `AudioData.sampleRate` & channel count so Windows 44.1 kHz audio devices stream Opus cleanly.
- **Mode B Encoder & Worker Stability (`encoder.html`, `JcefBrowserEngine`):** Always send frame `ack(seq)` in a `finally` block so `VideoFrame` errors can never stall the host push loop, and log internal worker console errors directly to the game log.

---

## [0.6.1] - 2026-12-29

### Fixed
- **Mode B Viewer Video (`LocalStreamBridge`):** Reassemble fragmented RFC 6455 WebSocket continuation frames so Chromium's ~128 KiB-chunked decoded `I420` frames (480p/720p) are delivered intact instead of dropped.
- **Mode B Decoder Startup Race (`ViewerStreamSurface` & `viewer.html`):** Wait until the viewer's WebSocket worker and `DecoderConfig` are ready before advancing `KeyframeGate`, force a keyframe on worker connect, and guard `VideoDecoder.decode` with `needKey` + auto-recovery so pre-keyframe delta frames can never crash the decoder.
- **Mode B Host Audio Capture (`SpatialAudioScript` & `StreamAudioTapScript`):** Expose the pre-spatial `MediaElementAudioSourceNode` on `window.__craftronAudio` so host Opus audio capture works even when `SpatialAudioScript` initialized first, without leaking the host's distance attenuation/pan into viewers' audio.
- **Mode B Server Config & Role Switch:** Reload `config/craftron-server.json` on server start (takes effect when reopening a LAN/singleplayer world without restarting the JVM), clear stale Mode A frames on role transitions, and add Mode B lifecycle logs for easier diagnosis.

---

## [0.6.0] - 2026-12-29

### Added (Milestone 6 — Mode B Live Host Streaming)
- **Optional Mode B Single-Browser Streaming (`allowModeBStreaming`):** One elected host player renders the web page inside an isolated blank Chromium profile (`CefRequestContext`) and streams encoded **VP8 (`L1T2` temporal layers) + Opus 48 kHz** video/audio to all viewers over a dedicated TCP relay port (`streamRelayPort`, default `25575`) so every player sees the exact same screen, login-free session, and ad timeline.
- **Dedicated TCP Stream Relay (`StreamRelayServer`):** Authenticated per-screen token relay with keyframe GOP ring buffer (instant keyframe on join), 2-stage backpressure (drop temporal layer 1 first, then skip to next keyframe), and throttled keyframe requests (`>= 500 ms`).
- **Host Election, Failover & Quality Step-Down (`HostElection`):** Deterministic lowest-latency host election with `hostEpoch` fencing, automatic quality step-down (`720p30 → 480p30 → 480p15`) on sustained congestion, 10-second heartbeat timeout, automatic failover to the next eligible player, and automatic fallback to Mode A (with shadow-synced URL/playback state) if no host remains or if a viewer cannot reach the relay port.
- **Spatial Viewer Pipeline (`ViewerStreamSurface`):** Viewers decode VP8 + Opus inside an internal WebCodecs/WebAudio worker and pull decoded I420 frames back over a token-gated loopback WebSocket (`127.0.0.1`) with spatial stereo panning and distance attenuation, keeping viewer RAM under ~150 MB.
- **Mode B Raw Input Relay:** Authorized viewers can click, scroll, and type on a Mode B screen with input forwarded to the active host (`allowModeBRemoteInput`, default `true`), showing a `"Controlled by <player>"` actionbar notice to the host.
- **Videotron Control Screen & Server Config:** Added Mode A / Mode B toggle, Take / Yield Host button, live host/quality badge (`LIVE • Host: <name> • <quality>`), and `stream` configuration block in `config/craftron-server.json` (`allowModeBStreaming: false` opt-in by default).

### Changed
- Bumped network protocol version from `4` to `5` to carry Mode B session announcements, host actions, and raw input relay payloads.

---

## [0.5.2] - 2026-12-29

### Added
- Standalone stream benchmark for Milestone 6 Phase 6A (`./gradlew :browser-core:streamBench`, packaged via `streamBenchJar`). It is a separate developer/QA tool and is not bundled into the mod JARs.

### Fixed
- Videos and sounds whose address redirects to another website (typically a CDN) no longer go silent for good. They now fade with distance like other media from foreign websites. The same goes for media in sandboxed iframes, and for media that gets its `crossorigin` attribute only after loading.
- The back of a bent screen is one closed wall. Panels in a diagonal row and beside a hollow curve used to look like separate pillars with narrow gaps to look through.
- Quitting the game while a web page is open no longer hangs now and then. Two threads could wait for each other forever while Chromium shut down, so the game process never ended. Quitting while a page is still opening could crash instead, which is fixed as well.
- Linux: Chromium starts in a new game directory. Before, every screen stayed on the standby image and the log said `ContentMainRun failed with exit code 28`, because Chromium asks to accept its terms on the first start of a browser profile and closed that window before anyone could answer. Existing browser profiles keep their logins.

---

## [0.5.1] - 2026-12-29

### Fixed
- Changing the resolution of a screen no longer leaves black bars around a page that does not move, which was most noticeable in a game window without focus. Chromium sometimes painted the new layout into a last frame of the old size; a proper frame is now requested.

---

## [0.5.0] - 2026-12-29

### Added (Milestone 5 — Curved & Corner Screens)
- **Curved LED Videotron Panel** (`craftron:curved_led_panel`): joins walls of ordinary panels into one screen that goes around a corner or along a curve. The page, the LED grid, and the cursor run on without a seam. Craft it from three LED panels in an L shape.
- The panel turns and shapes itself to fit its neighbors, like stairs do: round or sharp outer corners (sneak while placing for a sharp one), inner corners, hollow curves, and 45° pieces. Diagonal rows make wide curves, and a closed ring makes a round pillar.
- Clicking, scrolling, redstone, presets, shared pages, `maxScreenWidth`/`maxScreenHeight`, and the reach check work on every part of a bent screen. Its width counts panels along the wall.

### Changed
- Stereo sound follows the whole surface of a screen instead of its middle, so a screen that surrounds the player does not lean to one side. Flat screens sound the same as before.

Worlds from `0.4.x` open unchanged: two flat panels still only join in a straight line, and flat screens are saved exactly as before.

### Fixed
- **Chromium start failures are reported:** when Chromium cannot start, the engine now shows as failed with a message and logs likely causes. Before, it claimed to be ready while every screen stayed on the standby image, and quitting the game waited 5 seconds for it.
- The mouse wheel scrolls pages in the right direction on Linux: up scrolls up, down scrolls down. macOS gets the same correction but is untested. Windows is unchanged.
- NeoForge: the mod icon is declared with `iconFile` and `bannerFile` instead of the deprecated `logoFile`. This removes the loading warning screen in development clients. The icon now also appears next to Craftron in the mod list, not only in the info panel.

---

## [0.4.2] - 2026-12-29

### Added
- `resourceLogSeconds` in `config/craftron-client.json` (off by default) writes memory, CPU, Chromium processes, and screen activity (`[Resources]`) to the game log, to tell a leak from a heavy page or a full computer.
- The log warns when the launcher allows the game more than half of the computer's memory, which starves Chromium and a second game on the same PC.
- Settings introduced by an update are added to an existing `config/craftron-client.json`; everything already in it stays.

### Changed
- Screens run at 15 FPS at most (`unfocusedRenderFps`) while the player uses another window, and stop repainting while the game is minimized. Sound and synchronization continue.

---

## [0.4.1] - 2026-12-28

### Fixed
- Two games started from the same game directory (for example to test multiplayer on one PC) both show their screens. The second one was stuck on the standby pattern, because Chromium allows only one process per browser profile. It now uses its own profile (`craftron/browser-cache-2`, ...) locked via `ProfileDirectory`, with separate website logins.

---

## [0.4.0] - 2026-12-28

### Added (Milestone 4 — Shared Screens, Server Rules & Redstone)
- **Watching together:** opening a link, Back/Forward, play, pause, seeking, playback speed, and scrolling on a screen now reach everyone looking at it, whether done in the world or in the Remote GUI. Only the result is shared, never clicks or key presses.
- Players who join or come back later continue at the current position. Differences below 1.2 seconds are left alone.
- **Ads stay with the player who sees them:** a YouTube ad neither stops nor moves the video for others, and the player catches up once it is over.
- **Login pages stay private:** pages for signing in, and addresses carrying login tokens, are only shown to the player who opened them.
- **Server rules** in `config/craftron-server.json`: `maxScreenWidth`, `maxScreenHeight`, `requireOpToEditUrl`, `allowGuestInteraction`, `blockPrivateNetworks`, `domainAllowlist`, `domainBlocklist`. The server checks every request, explains refusals in chat, and takes the player back to the shared page. Players' browsers also stop redirects to forbidden addresses.
- **Redstone:** screens can ignore redstone (default), be turned on and off by it, or show one of 15 preset pages chosen by signal strength. Mode and presets are edited in the Remote GUI (`VideotronPresetScreen`).
- Milestone 4 QA checklist ([`docs/QA_CHECKLIST_M4.md`](docs/QA_CHECKLIST_M4.md)) and unit tests, including a simulation of several players with ads, buffering, and latency.

### Changed
- **Addresses in private networks (`localhost`, `127.0.0.1`, `192.168.x.x`, `*.local`, ...) are blocked by default**, also in singleplayer. Set `blockPrivateNetworks` to `false` to show pages from your own network.
- Client and server must run the same Craftron version (NeoForge payload protocol bumped to version `4`; added `S2C` payload support across Fabric & NeoForge).
- **Apply & Sync** only changes the page if the URL was edited, so changing e.g. the volume no longer takes everyone back to an earlier page.
- A screen reopened after freezing shows what the others are watching instead of the page this player last had open.

### Fixed
- Breaking the bottom-left panel of a screen no longer resets the URL, volume, and other settings of the remaining panels.
- Addresses containing characters such as `|` or `{` are accepted instead of being replaced with the default page.
- Text typed into the URL field survives resizing the game window.

---

## [0.3.1] - 2026-12-28

### Added
- Custom **Craftron (`CT`)** ocean-blue & voxel-cinema `512x512` mod icon (`assets/craftron/icon.png` for Fabric & NeoForge) and bilingual `README.md` / `README.id.md` documentation.
- Frame rate caps in `config/craftron-client.json`: `maxRenderFps` (default 30) and `maxRenderFpsHighRes` (default 24, for resolutions above 1280x720).

### Changed
- **Pausing the game pauses its Videotrons:** while the pause menu (`ESC`, also in multiplayer) or another pausing screen is open, videos and sound stop and nothing is uploaded to the GPU. Playback continues where it left off afterwards; media that was already paused stays paused.
- Frames are double-buffered, so the game no longer waits for Chromium to finish painting one.
- Faster color conversion, no extra copy of every frame for brightness changes, and distant small page changes are uploaded separately instead of as one large area.
- Switching between resolutions reuses frame memory instead of allocating it each time.
- The standby and download screens are only redrawn when they change.

### Fixed
- **Severe lag while the pause menu is open** near a playing Videotron.
- Hovering and scrolling no longer reach a Videotron behind an open screen.
- **Overlapping sound from invisible pages:** closing a browser never actually closed its Chromium page, so every page replaced by the Chromium budget, an unloaded chunk, a dimension change, or leaving the world kept playing. Closed pages now stop immediately. (The `0.3.0` note about closed tabs being released only covered the Java side.)
- **Game process not exiting (exit code 2, launcher opening its error console):** Chromium now terminates fully on exit instead of keeping the AWT event thread alive until Minecraft's shutdown watchdog fired.
- Endless focus recursion (`StackOverflowError`, logged as bare `Exception in thread "AWT-EventQueue-0"`) on every click and key press.
- Pages that process a video with their own Web Audio graph no longer get an `InvalidStateError` caused by spatial audio.
- Applying volume or other settings no longer restarts the page the player has browsed to.

---

## [0.3.0] - 2026-12-28

### Added (Milestone 3 — Spatial Audio & Performance Budgeting)
- **Spatial audio:** Videotron sound fades with distance (silent beyond `audioRadius`, default 24 blocks) and pans between left and right as the player turns. Media in iframes is covered too; cross-origin streams without CORS fade with distance but cannot pan.
- **Master Volume slider and Mute toggle** per screen in the Remote GUI, saved with the world and synced to all players.
- **Adaptive frame rate:** 30 FPS below 16 blocks, 15 FPS up to 40, 5 FPS up to 80, paused beyond that or when the screen is fully behind the camera.
- **Active Chromium budget:** only the nearest screens (default 8) stay live; the others freeze on their last frame and reopen the same page when approached.
- Client settings file `config/craftron-client.json` (`audioRadius`, `maxActiveBrowsers`).
- Milestone 3 Windows QA checklist ([`docs/QA_CHECKLIST_M3.md`](docs/QA_CHECKLIST_M3.md)) and unit tests for spatial audio, adaptive frame rate, screen placement, and Chromium budgeting.

### Changed
- The `update_videotron` packet carries volume and mute (NeoForge payload protocol bumped to version `3`), so client and server must run the same Craftron version.

### Fixed
- A powered-off Videotron no longer keeps playing sound.
- Closed browser tabs are released from memory instead of being retained until the game exits.
- Sanitized GitHub Actions artifact names on PR branches containing `/` (e.g., `1/merge`).

---

## [0.2.1] - 2026-12-28

### Fixed
- **LED Dot-Matrix Pixel Overlay:** Replaced coarse cutout-style overlay with smooth alpha-blended `RenderTypes.entityTranslucent` at ultra-fine SMD micro-LED pitch (64 micro-LEDs/block) so webpage text stays crystal-clear while preserving a realistic Videotron pixel texture.
- **Live Keyboard Typing Mode (`VideotronKeyboardScreen`):**
  - Fixed Minecraft `26.4.1` SDL3 scancode handling (`event.isEscape()` + new `McKeyMapper` using `InputConstants.KEY_*`) so `ESC`, `Enter`, `Backspace`, arrows, and shortcuts work reliably.
  - Activated Minecraft `26.4.1` SDL3 text input via `Minecraft.getInstance().onTextInputFocusChange(this, true/false)` so typed characters (`charTyped`) are delivered live into Chromium.
  - Removed background screen blur (`extractBackground` override) so the 3D Videotron stays sharp while typing, and added a clickable `Exit (ESC)` button.
- **Videotron Remote (`craftron:videotron_remote`):**
  - Overrode `LedPanelBlock.useItemOn` so right-clicking a panel with the Remote opens the Remote Control GUI (`Shift + Right-Click` opens Keyboard Mode) instead of being intercepted by `useWithoutItem`, while holding `BlockItem`s places blocks normally.
  - Added 24-block ranged raycast to `VideotronRemoteItem.use` so the Remote works from across the room.
- **Clean Game Shutdown:** Bounded JCEF disposal (`cefClient`/`cefApp.dispose()`) on a 2-second daemon thread so Minecraft's `ClientShutdownWatchdog` no longer hangs with exit code `2`.

### Added
- Multi-agent engineering & GitHub monitoring protocol ([`AGENTS.md`](AGENTS.md) and [`docs/AGENT_HANDOVER.md`](docs/AGENT_HANDOVER.md)).

---

## [0.2.0] - 2026-12-28

### Fixed (Milestone 1 QA Feedback)
- **Fixed premature screen disappearance & reload on camera turn:**
  - Overrode NeoForge's `getRenderBoundingBox` (`NeoForgeLedPanelRenderer`) to return the full multiblock `AABB` and updated `shouldRender` distance checks to measure from the screen center so frustum culling no longer hides the Videotron when the bottom-left controller block leaves view.
  - Replaced the 10-second render-access cleanup timeout in `VideotronClientManager` with chunk/BlockEntity presence checks — Chromium tabs now stay loaded and gently pause when looking away, resuming instantaneously without reloading.
- **Eliminated high-resolution (1080p / non-default) lag:**
  - Replaced per-pixel `NativeImage.setPixel` loops on the Minecraft render thread with direct `RGBA8_UNORM` `ByteBuffer` uploads via Minecraft 26.4.1's `CommandEncoder.writeToTexture`.
  - Added CEF dirty-rectangle partial updates (`Rectangle[] dirtyRects`) and frame-upload pacing (~35 Hz cap) so `1920x1080` and all resolution presets run smoothly.

### Added (Visual Polish & Milestone 2 — Direct Interaction & Remote)
- **Unlit Emissive Brightness & Contrast Controls:**
  - Switched Videotron quad rendering from shaded `RenderTypes.entitySolid` to pure unlit emissive `RenderTypes.text` so colors stay vibrant and bright day or night.
  - Added `VideotronBrightness` presets (`Standard`, `Vivid` [default], `High`, `Cinema`) powered by a zero-overhead 256-entry LUT in `browser-core`.
- **LED Dot-Matrix Pixel Pitch Effect:**
  - Added selectable SMD LED pixel grid overlay (`LED Grid: Off / Subtle / Vivid`) rendered across the multiblock surface for an authentic Videotron look.
- **Direct Crosshair Raycast Interaction (`VideotronRaycast` + `VideotronInteractionManager`):**
  - Live hover tracking with a glowing micro-cursor reticle rendered directly on the Videotron surface across all 6 orientations (walls, floors, ceilings).
  - Right-click the glowing front face with an empty hand to click links, search bars, and video controls directly in-world.
  - Scroll mouse wheel while holding the **Videotron Remote** (or Shift + Scroll) to smoothly scroll webpages via `MixinMouseHandler`.
- **Videotron Remote Item (`craftron:videotron_remote`):**
  - Craftable item added to the **Craftron** creative tab.
  - Right-click any panel with the Remote (or Shift + Right-click empty-handed) to open the upgraded Remote GUI with **Back / Forward / Reload / Home** navigation, URL bar, Resolution, Brightness, LED Grid Style, Power, and **Type (Keyboard Mode)**.
- **Transparent Live Keyboard Focus Mode (`VideotronKeyboardScreen`):**
  - Shift + Right-click a panel with the Remote (or click **Type** in the Remote GUI) to type directly into Google/YouTube while watching the live 3D Videotron unobstructed. Press `ESC` to exit.
- **Unit Tests:**
  - Added JUnit 5 coverage for dirty-rect partial GPU uploads, brightness/contrast LUT conversion, GLFW-to-AWT key mapping, and 6-face raycast UV projection.

---

## [0.1.0] - 2026-12-28

### Added (Milestone 1 — Foundation & Live Videotron MVP)
- **Modular 4-layer MultiLoader architecture** targeting **Minecraft Java Edition `26.4.1`** (Java 25, deobfuscated):
  - `browser-core`: Pure-Java Chromium off-screen rendering (OSR) engine powered by JCEF (`jcefmaven` 152.0.6) with zero Minecraft dependencies.
  - `common`: Loader-agnostic Minecraft mod core (blocks, multiblock topology, block entities, screen state, GUI, networking payloads, and dynamic texture rendering).
  - `fabric`: Thin Fabric Loader (`0.20.1`) & Fabric API (`0.170.1+26.4.1`) integration.
  - `neoforge`: Thin NeoForge (`26.4.1.5-beta`) integration.
- **LED Panel Block (`craftron:led_panel`)**:
  - Supports vertical walls (North/South/East/West) as well as **floor (Up)** and **ceiling (Down)** orientations.
  - Automatic rectangular **multiblock Videotron detection** that elects a single controller and merges adjacent coplanar panels into one seamless display surface.
  - Graceful fallback test-pattern / status overlay while Chromium runtime binaries are downloading or offline.
- **Automatic Chromium / JCEF Runtime Provisioning**:
  - Automatically downloads platform-matched JCEF binaries (Windows x64, Linux x64, macOS) on first launch into `.minecraft/craftron/jcef-bundle/` with progress reporting.
- **Videotron Configuration GUI**:
  - Right-click any LED Panel in a Videotron to open the control screen and set the target URL, resolution preset, and On/Off power state.
  - Synchronizes configuration updates between client and server via vanilla `CustomPacketPayload` networking.

[Unreleased]: https://github.com/mnaputra/craftron/compare/v0.6.4...HEAD
[0.6.4]: https://github.com/mnaputra/craftron/compare/v0.6.3...v0.6.4
[0.6.3]: https://github.com/mnaputra/craftron/compare/v0.6.2...v0.6.3
[0.6.2]: https://github.com/mnaputra/craftron/compare/v0.6.1...v0.6.2
[0.6.1]: https://github.com/mnaputra/craftron/compare/v0.6.0...v0.6.1
[0.6.0]: https://github.com/mnaputra/craftron/compare/v0.5.2...v0.6.0
[0.5.2]: https://github.com/mnaputra/craftron/compare/v0.5.1...v0.5.2
[0.5.1]: https://github.com/mnaputra/craftron/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/mnaputra/craftron/compare/v0.4.2...v0.5.0
[0.4.2]: https://github.com/mnaputra/craftron/compare/v0.4.1...v0.4.2
[0.4.1]: https://github.com/mnaputra/craftron/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/mnaputra/craftron/compare/v0.3.1...v0.4.0
[0.3.1]: https://github.com/mnaputra/craftron/compare/v0.3.0...v0.3.1
[0.3.0]: https://github.com/mnaputra/craftron/compare/v0.2.1...v0.3.0
[0.2.1]: https://github.com/mnaputra/craftron/compare/v0.2.0...v0.2.1
[0.2.0]: https://github.com/mnaputra/craftron/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/mnaputra/craftron/releases/tag/v0.1.0

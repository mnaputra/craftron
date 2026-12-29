# Craftron — Technical Handover & Multi-Agent Continuation Guide

**Repository:** `https://github.com/mnaputra/craftron`  
**Current Version:** `0.5.2+mc26.4.1` (SemVer 2.0.0)  
**Target Platform:** Minecraft: Java Edition `26.4.1` (Java 25, Deobfuscated) — **Fabric + NeoForge**  
**QA Environment:** Windows 10/11 (x64), Java 25  
**Lead Architect:** Antigravity (Google DeepMind)  
**Product Owner & QA Lead:** Naufal (`mnaputra`)

---

## 1. Current Project State (As of `v0.5.2`)

### Completed Milestones
- **Milestone 1 (`v0.1.0`) — Foundation & Live Videotron MVP:**
  - 4-module MultiLoader Gradle setup (`browser-core`, `common`, `fabric`, `neoforge`) on Java 25 + Gradle 9.9.4.
  - Headless JCEF 152 Chromium engine (`me.friwi:jcefmaven:152.0.6`) with zero JOGL/Swing dependency and automatic runtime binary download into `.minecraft/craftron/jcef-bundle/`.
  - `craftron:led_panel` block supporting all 6 orientations (walls N/S/E/W, floor UP, ceiling DOWN) with automatic rectangular multiblock merging/splitting (`MultiblockSolver` + `LedPanelMultiblockManager`).
  - Client-server configuration sync via vanilla `CustomPacketPayload` (`UpdateVideotronPayload`).
  - GitHub Actions CI/CD (`.github/workflows/build.yml`) auto-building Fabric & NeoForge JARs and publishing GitHub Releases on `v*` tags.
- **Milestone 2 (`v0.2.0` + hotfix `v0.2.1`) — Direct Interaction, Remote & Performance:**
  - Zero-loop GPU texture upload via `CommandEncoder.writeToTexture` with direct RGBA `ByteBuffer` and CEF `dirtyRects` partial updates (~100x faster at `1920x1080`).
  - Full multiblock AABB frustum culling fix (`LedPanelBlockEntity.computeWorldBounds()` + NeoForge `getRenderBoundingBox`) and non-unloading Chromium session lifecycle (pauses gently when looking away instead of closing/reloading).
  - Unlit emissive screen rendering (`RenderTypes.text`) + smooth translucent fine-pitch SMD LED dot-matrix overlay (`RenderTypes.entityTranslucent`, 64 micro-LEDs/block, `LedPixelStyle`).
  - Direct crosshair hover cursor reticle, empty-hand right-click web clicking, Remote/Shift scroll wheel interception (`MixinMouseHandler`), unblurred live Keyboard Focus Mode (`VideotronKeyboardScreen` using SDL3 `onTextInputFocusChange` + `McKeyMapper`), and `craftron:videotron_remote` item (up-close + 24-block ranged reach).
  - Bounded daemon JCEF shutdown (prevents `ClientShutdownWatchdog` exit code 2).
  - **QA:** M1 and M2 checklists signed off by Naufal on the `v0.2.1` build.
- **Milestone 3 (`v0.3.0`) & Patch (`v0.3.1`) — Spatial Audio, Lifecycle Fixes & Pixel/Pause Performance:**
  - Distance-attenuated spatial audio + directional stereo panning via idempotent WebAudio injection (`SpatialAudioScript` + `SpatialAudioCalculator`), covering iframes, preserving site-owned Web Audio graphs, and safely falling back to `el.volume` for non-CORS cross-origin media.
  - Per-screen **Master Volume (`0%..100%`)** slider and **Mute** toggle in `VideotronControlScreen`, persisted in `LedPanelBlockEntity` and synced via `UpdateVideotronPayload` (NeoForge payload protocol v3), without restarting playback on apply.
  - Real native browser teardown (`CraftronOsrBrowser.closeForGood()` + `CefApp` termination wait for exit code 0) and deduplicated focus forwarding (`setFocus`).
  - Pause-menu suspension (`DisplayActivity`, `MediaPauseScript`, `isPaused() || gui.isPausing()`) stopping media playback, audio polling, and GPU uploads behind `ESC`/pause screens, plus double-buffered `BrowserFrameBuffer`, vectorizable 32-bit `ColorAdjustment`, multi-rect `DirtyRegion`, and `maxRenderFps`/`maxRenderFpsHighRes` client config caps.
  - Custom `512x512` `CT` mod icon (`assets/craftron/icon.png`) and bilingual `README.md` / `README.id.md`.
  - **QA:** Full M3 checklist (Sections 1–7) signed off by Naufal on `v0.3.1` ([`QA_CHECKLIST_M3.md`](QA_CHECKLIST_M3.md)).
- **Milestone 4 (`v0.4.0`) & Patches (`v0.4.1`, `v0.4.2`) — Mode A Multiplayer Sync, Server Rules, Redstone, Profile Lock & Resource Control:**
  - Pure-Java outcome-based 2-way session sync (`DisplaySync`, `SharedDisplayState`, `SyncConflictResolver`, `PageAddresses`) + `PageSyncScript` (`CefMessageRouter` / `CefDisplayHandler.onAddressChange`) sharing URL, play/pause, timestamp, playback rate, and scroll across players with ad-desync isolation, private login-page keeping, late-joiner catch-up, and controller-break settings handover.
  - Centralized C2S & S2C payload registration (`CraftronNetwork`, `PROTOCOL_VERSION = "4"`), `VideotronServer`, `ActionThrottle`, and `IPlatformHelper.sendToTracking`/`sendToPlayer`.
  - Server rules & SSRF guard (`CraftronServerConfig`, `NavigationRules`, `PrivateNetworks`, JCEF `NavigationHandler`) enforcing max size, permissions, domain allow/block lists, and `blockPrivateNetworks` (`config/craftron-server.json`).
  - Redstone `IGNORE` / `POWER_SWITCH` / `PRESET_SELECTOR` (1–15) with `VideotronPresetScreen` editor.
  - Per-process Chromium profile claiming (`ProfileDirectory`, `craftron/browser-cache`, `browser-cache-2`, ...) in `v0.4.1` so multiple clients sharing one game folder all render live screens.
  - Unfocused (`unfocusedRenderFps`) & minimized window throttling + background `[Resources]` logging (`resourceLogSeconds`) & launcher `-Xmx` warning (`ResourceMonitor` / `ResourceLog`) in `v0.4.2`.
  - **QA:** Full M4 checklist (Sections 1–9) signed off by Naufal on `v0.4.2` ([`QA_CHECKLIST_M4.md`](QA_CHECKLIST_M4.md)).
- **Milestone 5 (`v0.5.0`) & Patches (`v0.5.1`, `v0.5.2`) — Curved & 90° Corner Wrap-Around Videotrons + Stability Fixes:**
  - `craftron:curved_led_panel` block with stair-like self-fitting shapes (outer sharp/round corners, inner corners, hollow curves, 45° diagonals, closed pillars), continuous strip topology (`CurvedMultiblockSolver` / `ColumnPath` / `PanelSegment`), multi-facet rendering, surface-distributed spatial audio, and multi-segment 3D raycast (`§3.14`).
  - Bundled fixes in `v0.5.0`: explicit JCEF native startup failure reporting & fast shutdown (PR #9), Linux/macOS scroll direction fix (`WheelRotation`, PR #10), and NeoForge `iconFile`/`bannerFile` metadata fix (PR #11).
  - Released in `v0.5.1`: resolution-change black-bar/letterbox repaint fix (`CraftronOsrBrowser.resizeViewport` + `VideotronClientManager`, PR #12).
  - Released in `v0.5.2`: redirected non-CORS media audio probe (`SpatialAudioScript`, PR #13), closed rear casing notches behind diagonal/hollow curved screens (`ScreenPlacement.notches()` + `submitCasing`, PR #15), AWT EDT `CefApp.dispose()` exit-deadlock fix (`JcefBrowserEngine.disposeAfterPages`, PR #16), Linux `--no-first-run` EULA fix (PR #18), and standalone Phase 6A stream benchmark harness (`browser-core/src/bench`, PR #14).
  - **QA:** M5 Sections 1–9 signed off; Sections 10–12 ([`QA_CHECKLIST_M5.md`](QA_CHECKLIST_M5.md)) and Phase 6A Windows benchmark ([`QA_CHECKLIST_M6A.md`](QA_CHECKLIST_M6A.md)) ready for unified `v0.5.2` testing.

### Next Up
- **Phase 6A Spike:** **PASSED (GO)** on both Linux and Naufal's Windows 11 laptop (real YouTube `720p30`: 55% extra CPU, 132 ms latency, 139 MB viewer RAM, 0 errors over 321 s; [`M6_PHASE_6A_REPORT.md`](M6_PHASE_6A_REPORT.md), [`QA_CHECKLIST_M6A.md`](QA_CHECKLIST_M6A.md)).
- **Phase 6B (`feat/m6-host-stream` → `v0.6.0`):** **Milestone 6 — Mode B: True Single-Browser Host-Streamed Video & Audio**, finalized with Phase 6A refinements in [`M6_MODE_B_SPEC.md`](M6_MODE_B_SPEC.md).

---

## 2. Codebase Map

```text
craftron/
├── AGENTS.md                           # Mandatory rules for all agents
├── gradle.properties                   # Single source of truth for SemVer & MC/loader/JCEF versions
├── build-logic/                        # Shared MultiLoader Gradle conventions
├── browser-core/                       # PURE JAVA 25 — ZERO Minecraft imports!
│   ├── src/main/java/org/cef/browser/
│   │   └── CraftronOsrBrowser.java     # Pure headless CefBrowser_N subclass (no JOGL/Swing)
│   └── src/main/java/io/github/mnaputra/craftron/browser/
│       ├── BrowserConfig.java          # Install/cache paths, target FPS, custom CEF path
│       ├── BrowserEngine.java          # Engine lifecycle interface
│       ├── BrowserFrameBuffer.java     # Double-buffered RGBA frames; the render thread never waits
│       ├── BrowserStatus.java          # UNINITIALIZED/DOWNLOADING/INITIALIZING/READY/FAILED/SHUTDOWN
│       ├── BrowserSurface.java         # Per-Videotron Chromium tab interface (incl. frame rate & spatial audio)
│       ├── PageState.java              # What a page shows now: address, main media, scroll position
│       ├── PrivateNetworks.java        # Recognizes private addresses in every spelling browsers accept (no DNS)
│       ├── ColorAdjustment.java        # BGRA -> RGBA with brightness/contrast (vectorizable int math)
│       ├── DirtyRegion.java            # Up to 8 separate changed rectangles, full frame above 55%
│       ├── TestPatternRenderer.java    # Procedural standby/download progress frame renderer
│       ├── ProfileDirectory.java       # Claims a Chromium profile directory for this game process
│       ├── ResourceMonitor.java        # Memory/CPU of the game, Chromium and the computer; never on the render thread
│       ├── UrlSanitizer.java           # Scheme allowlist (http/https/about:blank)
│       └── jcef/
│           ├── JcefBrowserEngine.java  # CefAppBuilder async installer + bounded shutdown
│           ├── JcefBrowserSurface.java # BrowserSurface implementation
│           ├── MediaPauseScript.java   # Pauses/resumes page media together with the game
│           ├── PageReport.java         # Parses one (untrusted) message of PageSyncScript
│           ├── PageSyncScript.java     # Reports media, ads & scroll through window.craftronQuery; applies shared state
│           └── SpatialAudioScript.java # Idempotent WebAudio gain/pan script injected into every frame
├── common/                             # LOADER-AGNOSTIC Minecraft 26.4.1 core
│   └── src/main/java/io/github/mnaputra/craftron/
│       ├── block/
│       │   ├── AbstractLedPanelBlock.java      # Shared by both panels: useItemOn (Remote/BlockItem), click, redstone, rebuilds
│       │   ├── LedPanelBlock.java              # 6-way flat block
│       │   ├── CurvedLedPanelBlock.java        # Wall block with facing + shape; outline, placement, rotate/mirror
│       │   ├── CurvedPanelShape.java           # Block state values for PanelProfile.Shape
│       │   ├── LedPanelBlockEntity.java        # ValueInput/Output persistence, computeWorldBounds(), sync
│       │   └── LedPanelMultiblockManager.java  # World BFS <-> MultiblockSolver / CurvedMultiblockSolver bridge
│       ├── client/
│       │   ├── CraftronClient.java             # Shared client init, tick, world unload, shutdown hooks
│       │   ├── CraftronClientConfig.java       # config/craftron-client.json (audio radius, browser budget, FPS caps)
│       │   ├── CraftronClientHooks.java        # Server-safe hook indirection
│       │   ├── LedPanelBlockEntityRenderer.java# Unlit emissive screen + translucent LED grid + cursor dot
│       │   ├── LedPanelRenderState.java        # MC 26.4 BlockEntityRenderState snapshot
│       │   ├── McKeyMapper.java                # MC 26.4.1 InputConstants (SDL3 scancodes) -> AWT KeyEvent
│       │   ├── ResourceLog.java                # Optional [Resources] log lines and the launcher memory warning
│       │   ├── VideotronClientManager.java     # BrowserEngine <-> GPU manager; tickSessions() = budget, FPS, audio
│       │   ├── VideotronControlScreen.java     # Full Remote Control GUI (Nav, URL, Res, Power, Brightness, Grid)
│       │   ├── VideotronInteractionManager.java# Crosshair hover tracking, click, and scroll dispatch
│       │   ├── VideotronKeyboardScreen.java    # Unblurred live typing overlay (SDL3 text input)
│       │   ├── VideotronPresetScreen.java      # Editor for the 15 redstone presets
│       │   └── VideotronSyncReceiver.java      # S2C payloads -> client mirror of SharedDisplayState
│       ├── config/
│       │   ├── CraftronServerConfig.java       # config/craftron-server.json: sizes, permissions, navigation rules
│       │   └── NavigationRules.java            # Private network, allowlist & blocklist verdicts; also sent to clients
│       ├── item/VideotronRemoteItem.java       # Remote item (up-close + 24-block ranged raycast)
│       ├── mixin/MixinMouseHandler.java        # Intercepts MouseHandler.onScroll(JDD)V for web scrolling
│       ├── network/
│       │   ├── CraftronNetwork.java            # List of all payloads + PROTOCOL_VERSION; loaders only register it
│       │   ├── VideotronServer.java            # All C2S handling: reach, permissions, rules, broadcasts
│       │   ├── ActionThrottle.java             # Per-player packet limit
│       │   └── *Payload.java                   # Update/UpdatePreset/Navigate/Report* (C2S), Sync* (S2C)
│       ├── platform/                           # IPlatformHelper SPI + CraftronServices
│       ├── registry/CraftronRegistry.java      # Loader-bound object holders
│       ├── sync/                               # Mode A, pure Java (no Minecraft imports)
│       │   ├── DisplaySync.java                # Client state machine between browser and server, per screen
│       │   ├── SharedDisplayState.java         # Page + playback + scroll; authoritative on the server, mirrored on clients
│       │   ├── SyncConflictResolver.java       # Who wins, expected time, drift correction, ad isolation
│       │   ├── PlaybackReport.java             # HEARTBEAT / CLAIM / YIELD
│       │   └── PageAddresses.java              # Same page? Shareable, or a personal login page?
│       └── videotron/
│           ├── AdaptiveFrameRate.java          # Distance -> 30/15/5/1 FPS tiers
│           ├── BrowserBudget.java              # Picks which screens may own a live Chromium instance
│           ├── CurvedMultiblockSolver.java     # Which panels continue each other; unrolls bent walls into strips
│           ├── CurvedPanelFitter.java          # Turns and shapes a curved panel to fit its neighbors
│           ├── DisplayActivity.java            # What a screen may do now: media, repainting, FPS, upload pacing
│           ├── LedPixelStyle.java              # OFF / SUBTLE / VIVID
│           ├── MultiblockSolver.java           # Pure-math 6-face right-handed rectangle solver
│           ├── PanelProfile.java               # How a panel's surface runs through its block: shape + facing
│           ├── RedstoneMode.java               # IGNORE / POWER_SWITCH / PRESET_SELECTOR
│           ├── ScreenPlacement.java            # Pure-math surface as facets (quads): UVs, center, distance, behind-camera test
│           ├── SpatialAudioCalculator.java     # Pure-math gain falloff & stereo pan
│           ├── VideotronBrightness.java        # STANDARD / VIVID / HIGH / CINEMA
│           ├── VideotronRaycast.java           # Pure-math 3D hit / line of sight -> (u, v, px, py)
│           └── VideotronResolution.java        # 640x360 .. 1920x1080 viewport presets
├── fabric/                             # Thin Fabric 26.4.1 adapter (JiJ bundles browser-core)
├── neoforge/                           # Thin NeoForge 26.4.1 adapter (JarJar bundles browser-core + AABB override)
└── docs/
    ├── AGENT_HANDOVER.md               # This document
    ├── M6_PHASE_6A_REPORT.md           # Results of the Phase 6A stream benchmark (browser-core/src/bench)
    ├── M6_MODE_B_SPEC.md               # Finalized Phase 6A spike & Mode B streaming architecture spec
    ├── QA_CHECKLIST_M1.md              # Completed M1 Windows QA checklist
    ├── QA_CHECKLIST_M2.md              # Completed M2 + v0.2.1 Windows QA checklist
    ├── QA_CHECKLIST_M3.md              # Completed M3 Windows QA checklist
    ├── QA_CHECKLIST_M4.md              # Completed M4 multiplayer, server rules & redstone QA checklist
    └── QA_CHECKLIST_M5.md              # Completed M5 curved/corner screens & resize fix QA checklist
```

---

## 3. Critical Minecraft `26.4.1` & JCEF Gotchas (Do NOT Re-Introduce!)

1. **Minecraft `26.4.1` uses SDL3 scancodes (`InputConstants.KEY_*`), NOT GLFW key codes:**
   - `KEY_ESCAPE = 41`, `KEY_RETURN = 40`, `KEY_BACKSPACE = 42`, `KEY_A = 4..KEY_Z = 29`.
   - Always check `event.isEscape()` and map via `McKeyMapper`.
   - **SDL3 Text Input Activation:** Any custom `Screen` wanting `charTyped(CharacterEvent)` MUST call `Minecraft.getInstance().onTextInputFocusChange(this, true)` in `init()` and `false` in `removed()`.
2. **Screen Background Blur:**
   - Override `extractBackground(GuiGraphicsExtractor)` as a no-op if a screen should leave the 3D world crisp and unblurred.
3. **RenderPearl GPU Texture Uploads:**
   - `DynamicTexture` was replaced by `TextureResources` + `ExternalTextureProvider` + `CommandEncoder.writeToTexture(gpuTex, directRgbaByteBuffer, 0, 0, destX, destY, rectW, rectH)`.
   - Never copy pixel-by-pixel on the render thread — keep all color conversion inside `BrowserFrameBuffer` on CEF's background paint thread.
   - Never block the render thread on `BrowserFrameBuffer`'s lock: `uploadRgba` uses `tryLock` and retries on the next game frame. There is no raw copy of the page, so a brightness change asks Chromium to repaint (`requestRepaint()`).
4. **RenderTypes & Shading:**
   - `RenderTypes.entitySolid` applies directional diffuse shading (makes Videotrons look dim). Use `RenderTypes.text` for the main unlit emissive screen, and `RenderTypes.entityTranslucent` for soft alpha-blended overlays (LED grid & hover cursor).
5. **Frustum Culling on NeoForge vs Fabric:**
   - NeoForge patches `LevelExtractor` to frustum-cull via `IBlockEntityRendererExtension.getRenderBoundingBox(T)`. Always keep `NeoForgeLedPanelRenderer.getRenderBoundingBox` returning `blockEntity.computeWorldBounds()`.
6. **JCEF Split-Package Protection:**
   - `browser-core` bundles `jcefmaven` + `jcef-api` + `commons-compress` into a single JAR and strips `CefBrowserOsr*.class` / `CefRenderer*.class` + `jogl-all` / `gluegen-rt`. Do NOT add `jcef-api` as a separate dependency in `fabric` or `neoforge`, or NeoForge JPMS will crash with a split-package error on `org.cef.browser`.
7. **Screen Registry & Sounds in MC `26.4.1`:**
   - Open screens via `Minecraft.getInstance().gui.setScreen(...)`.
   - Block sounds use `BlockSoundSets.METAL` (`net.minecraft.world.level.block.sounds.BlockSoundSets`).
   - BlockEntityRenderers register into `BuiltInClientRegistries.BLOCK_ENTITY_RENDERER` (Fabric) / `DeferredRegister.create(ClientRegistries.BLOCK_ENTITY_RENDERER, MOD_ID)` (NeoForge).
8. **WebAudio Capture Is Irreversible (`SpatialAudioScript`):**
   - `createMediaElementSource` on a cross-origin stream without CORS outputs permanent silence for that element. Only capture `blob:`/`data:` media and media that passes the `captureStream()` probe; scale `el.volume` for everything else.
   - Never decide by address: `currentSrc` keeps the original URL after a redirect, so a same-origin URL may play media of another origin (typically a CDN). `captureStream()` throws `SecurityError` for exactly the media Web Audio would silence, but only once the element has data (`readyState >= 1`); before that it succeeds for everything.
   - The probe has side effects to contain: Chromium adds live tracks to the returned stream whenever the element loads something else (stop them in `onaddtrack`), and stopping them cuts off a stream the page has taken from the same element (such elements are not probed).
9. **Native Browser Creation Is Asynchronous:**
   - JCEF silently drops calls such as `setWindowlessFrameRate` until the native browser exists (`CraftronOsrBrowser.isNativeReady()`), so `tickSessions()` re-applies pause, FPS, and audio on every pass.
10. **Closing & Focusing Native Browsers (`CraftronOsrBrowser`):**
   - `CefBrowser.close(true)` alone is vetoed by JCEF: the page stays alive and audible, `CefApp` never terminates, and the game process hangs on exit. Always use `closeForGood()`, and never close inside `onAfterCreated` (native crash).
   - **Lock order at exit:** `CefApp.dispose()` locks the `CefApp` and then the browser map of each `CefClient`. A closing page (`CefClient.onBeforeClose` → `cleanupBrowser`) locks them the other way around, on the AWT event thread. Disposing on any other thread can therefore deadlock, and the process never ends. Dispose only through `JcefBrowserEngine.disposeAfterPages`, which waits (max 3 s) for all pages to close and then disposes in an AWT event of its own. Waiting for `onBeforeClose` alone is not enough, because JCEF takes these locks after calling it.
   - For the same reason, do not use `CefAppBuilder.build()`: it adds a shutdown hook that calls `CefApp.dispose()` on its own thread. The engine calls `install()` and `CefInitializer.initialize()` instead, and has its own hook.
   - This was reproduced and tested on Linux. Windows uses the same message pump on the AWT event thread. macOS pumps on the AppKit thread instead, so there the wait only makes the deadlock unlikely.
   - Forward `setFocus` only on changes; `CefClient.onGotFocus` calls it back and recurses until `StackOverflowError`.
   - `getUIComponent()` must not return `null`.
11. **Detecting the Pause Menu:**
   - `Minecraft.isPaused()` stays `false` in multiplayer and LAN worlds. Also check `Minecraft.gui.isPausing()` (there is no `Minecraft.screen`; use `gui.screen()`).
   - `BrowserSurface.setPaused(true)` only slows repainting. Pages stay "visible" and keep decoding video until `setMediaPaused(true)`.
12. **Verified JCEF `152.0.6` & Networking Limits (For M4 / M6):**
   - `CefAudioHandler` / `GetAudioHandler` does **not** exist in `me.friwi:jcef-api:152.0.6` or its native `libjcef`. Do not add `--enable-media-stream` (exposes host system audio to all sites). Use WebAudio / `captureStream` in JS (non-CORS cross-origin media cannot be captured).
   - Packet limits on MC's TCP channel are 32 KB (C2S) and 1 MB (S2C) — never send raw video streams on MC's main TCP connection.
   - `UrlSanitizer` only normalizes and permits private addresses. Always run `NavigationRules.check` before showing a URL that a player or a stored preset supplies.
   - Chromium allows one process per `root_cache_path`. A second process reports `READY` but never opens a page, so always take the path from `ProfileDirectory.claim`.
   - Never drop `--no-first-run`. On Linux, Chromium shows a terms dialog (`ShowEulaDialog`) when the profile has neither a `First Run` nor an `EULA Accepted` file. JCEF renders off-screen with CEF's external message pump, whose `Run` returns after 10 ms, so the dialog closes unanswered and the start ends with exit code 28 (`CHROME_RESULT_CODE_EULA_REFUSED`). This happens in every Linux session (X11 and Wayland, with or without a desktop), and CEF ignores `initial_preferences`. With the switch, Chromium never writes `First Run`, so it is needed on every start, not only the first.
   - After `wasResized`, the last frame of a page that does not move can keep the old size, with the new layout letterboxed into it. `VideotronClientManager` therefore repeats `BrowserSurface.resize` periodically, which asks for a repaint until the frame has the right size.
13. **Shared Screens (Mode A) Invariants:**
   - Every client reports only outcomes that follow an input of its own player (`DisplaySync.onPlayerAction/onPlayerWheel`), or its own playback while it is the leader. Reporting anything else makes clients answer each other's redirects, autoplay, and ads forever.
   - Exactly one client at a time leads playback (heartbeat every 2 s, replaced after 5 s of silence). It yields while it shows an ad or is paused by the pause menu.
   - YouTube plays ads in the same `<video>` element as the content, and changes the address before the new video replaces the old one: never trust `currentTime` while `adShowing` or not `settled`.
   - A reloaded page keeps reporting until the new document arrives; `PageReport.document()` tells them apart.
   - Times are `System.nanoTime()` based and never cross the network as absolute values. Do not use `Util.getMillis()`: the client replaces its time source.
   - Change a page only through `VideotronServer.showPage` or `SharedDisplayState.navigate`; block entity updates do not overwrite the playback of an unchanged revision.
   - Any payload change must raise `CraftronNetwork.PROTOCOL_VERSION`.
   - Plain `/setblock ... air` and `/fill` skip `preRemoveSideEffects`, so only breaking a controller panel (or `destroy`) hands its settings on.
14. **Curved & Corner Screens (M5) Invariants:**
   - Everything follows from `PanelProfile.path()`: the way a panel's surface runs through its block, from the viewer's left to the viewer's right. Two panels belong together when the right end of one is the left end of the other (`CurvedMultiblockSolver.joins`). Models, outlines, quads, UVs, and hits must all come from that path, or gaps and wrong clicks appear.
   - `facing` and the direction to its right (`facing.getCounterClockWise()`) are the **two** sides a curved panel is seen from.
   - Shapes: `OUTER_CURVE` and `OUTER_CORNER` (bulge towards the viewer), `SLANT` (45°, also for diagonal rows), `INNER_CURVE` (hollow; the walls stand diagonally behind it), `INNER_CORNER` (sits in the corner cell of a room between two walls that already touch, so it has zero width and shows nothing itself).
   - Two **flat** panels join only in a straight line, even where their edges touch at a corner. Changing that would merge separate screens in existing worlds.
   - Components without any curved panel take the old path (`rebuildFlat` + `MultiblockSolver`), including floors and ceilings. The controller saves `Strip` (one code per column: shape and facing) only for screens that are not flat, so flat screens are saved as in `v0.4.x`.
   - Width limits count columns, not blocks of distance; `ScreenPlacement.length()` is the arc length used for `u`.
   - `CurvedPanelFitter.refit` turns a panel only when that continues **more** neighbors than before; otherwise neighboring curved panels would keep turning each other. Refits use `Block.UPDATE_SKIP_ON_PLACE` to avoid rebuilding recursively.
   - Neighboring facets share the exact same `double` corner values. Computing a corner twice leaves hairline gaps.
   - Outlines are boxes that reach a little in front of a curved surface. Never project the outline hit onto the screen; use `LedPanelBlockEntity.lookedAt(eye, hit)`, which follows the line of sight to the surface.
   - A closed ring (`ScreenPlacement.closed()`) starts at the old controller, so the page does not turn around the pillar when a panel is replaced.
   - Panels that continue each other diagonally touch only along one upright edge. `ScreenPlacement.notches()` lists these gaps and `LedPanelBlockEntityRenderer.submitCasing` closes them, because a block model does not know how its neighbors are shaped.
   - `assets/craftron/models/block/curved_led_panel_*.json` use rotated elements that match `CURVE_SEGMENTS = 8`. Changing the number of segments means regenerating them.

---

## 4. Roadmap & Specifications for Incoming Agents

### Milestone 3 (`v0.3.0`) — Spatial Audio & Performance Budgeting (Released — QA Signed Off With Post-Release Fix)
**Target Branch:** `feat/m3-spatial-audio` (merged into `develop` via PR #1, tagged `v0.3.0`)

1. **Distance & Directional Stereo Spatial Audio:**
   - Enhance `JcefBrowserSurface.setAudioSpatial(float gain, float pan)` with an idempotent WebAudio wrapper (`AudioContext` + `MediaElementAudioSourceNode` + `GainNode` + `StereoPannerNode`) cached per `<video>`/`<audio>` element (fallback to `el.volume = gain` when CORS blocks WebAudio capture on cross-origin streams).
   - Compute real-time `gain` (distance attenuation using inverse-square / smoothstep curve from `0` to configurable `audioRadius`, default `24` blocks; `0` outside radius) and `pan` (`dot(playerRightVector, dirToScreenCenter)` clamped to `[-1, +1]`) every ~5 ticks in `VideotronClientManager`!
   - Add per-screen **Master Volume (`0%..100%`)** + **Mute toggle** to `LedPanelBlockEntity`, `UpdateVideotronPayload`, and `VideotronControlScreen`.
2. **Adaptive Performance & Memory Budgeting:**
   - Distance-based dynamic FPS scaling (`30 FPS` when `< 16` blocks, `15 FPS` at `16–40` blocks, `5 FPS` at `40–80` blocks, paused `1 FPS` beyond `80` blocks or facing completely away).
   - Configurable client max active Chromium instances budget (e.g., default `8` nearest Videotrons live; farther ones display standby thumbnail until player approaches).
3. **Unit Tests Required:**
   - Pure-math `SpatialAudioCalculator` + JUnit 5 tests verifying distance falloff, mute outside range, and left/center/right stereo pan sign across player yaw angles.

### Milestone 4 (`v0.4.0`) — Mode A Multiplayer Sync, Permissions & Redstone Control (Released — QA Signed Off)
**Target Branch:** `feat/m4-multiplayer-redstone` (merged into `develop` via PR #5, tagged `v0.4.0`)

1. **Mode A: Outcome-Based 2-Way Shared Browser Sync (NO Raw Click / Keystroke Relay):**
   - **Never forward raw `(u, v)` clicks or keystrokes across client browsers in Mode A:** ads, recommendations, layouts, and logged-in Google/YouTube sessions differ per player, so replaying one player's click on another player's browser can press wrong links or act inside someone else's account.
   - Instead, synchronize **state outcomes** 2-way with the Minecraft server as authoritative coordinator:
   - **A. Bidirectional URL & Navigation Sync (`CefDisplayHandlerAdapter.onAddressChange`):**
     - Whenever any player causes Chromium to navigate (clicking a YouTube video/link in-world, SPA route change, Back/Forward/Reload, or search), the acting client notifies the server (`C2S` payload).
     - Server validates permissions & domain rules, updates `LedPanelBlockEntity.url` with monotonic `stateRevision`, and broadcasts `S2C` to all tracking clients (with anti-echo suppression so servers/clients never loop).
     - Rejected URLs revert the sender's browser back to the authoritative server URL and notify the player.
   - **B. Media Playback, Timestamp, Scroll & Late-Joiner Sync (`MediaSyncScript` + `CefMessageRouter`):**
     - Use JCEF `CefMessageRouter` (`window.cefQuery`) + `MediaSyncScript` to report `<video>`/`<audio>` `paused`, `currentTime`, and `window.scrollX/scrollY` on play/pause/seek/scroll plus a ~1–2s heartbeat from the active/interacting client.
     - Server stores canonical `(mediaPlaying, mediaTimeSec, mediaUpdatedEpochMs, scrollX, scrollY, stateRevision)` and broadcasts `S2C` to other watching clients.
     - Receiving clients match scroll, play/pause, and seek only when drift `|localTime - expectedServerTime| > 1.2s` (extrapolated by elapsed server time). Late-joiners / chunk-reloads automatically catch up to the live URL and timestamp.
   - **C. Ad-Desync Isolation:**
     - When YouTube is playing an ad (`.ad-showing` / `.ad-interrupting`), do **not** report `currentTime` or `paused` to the server. Once the ad finishes, immediately seek the local video forward to the server's `expectedTime`.
   - **D. S2C Payload Registration (`fabric` + `neoforge` + `IPlatformHelper`):**
     - Register `S2C` custom payloads on both Fabric (`PayloadTypeRegistry.clientboundPlay()`) and NeoForge (`registrar.playToClient(...)`) and add `sendToTracking` / `sendToPlayer` helpers in `IPlatformHelper` (bump NeoForge protocol version).
2. **Redstone Integration (`LedPanelBlock` + `LedPanelBlockEntity`):**
   - Add `RedstoneMode` enum (`IGNORE`, `POWER_SWITCH`, `PRESET_SELECTOR`).
   - `POWER_SWITCH`: high Redstone signal across any panel in the multiblock turns Videotron ON; low turns it OFF.
   - `PRESET_SELECTOR`: analog Redstone signal strength `1..15` loads saved URL preset `#1..#15` (`0` = powered off or home URL), debounced so steady signals never spam reloads.
   - Add preset list editor UI + `RedstoneMode` selector inside `VideotronControlScreen` and sync via server packet.
3. **Server Security, Permissions & SSRF Guard (`config/craftron-server.json`):**
   - Configurable `maxScreenWidth` (24), `maxScreenHeight` (16), `requireOpToEditUrl` (false), `allowGuestInteraction` (true), `blockPrivateNetworks` (true — blocks `localhost`, `127.0.0.1`, RFC1918 LAN IPs, and link-local addresses in URL validation), `domainAllowlist`, `domainBlocklist`.
   - Enforce all domain, SSRF, permission, and multiblock dimension checks server-side across all C2S handlers and `LedPanelMultiblockManager`.
4. **Unit Tests Required:**
   - Pure-Java JUnit 5 tests for `SyncConflictResolver` (`stateRevision`, anti-echo, timestamp drift math, ad-isolation rules), `CraftronServerConfig` (domain matching + SSRF private-network blocking), and `RedstoneMode` `0..15` preset mapping.

### Milestone 5 (`v0.5.0`) — Curved & 90° Corner Wrap-Around Videotrons (Released — QA Signed Off)
**Target Branch:** `feat/m5-curved-corner` (merged into `develop` via PR #8, tagged `v0.5.0`; how it was built: §3.14; post-`v0.5.0` resize fix merged in PR #12)

1. **Curved & Corner LED Panels (`craftron:curved_led_panel` + `LedPanelBlock` Compatibility):**
   - Introduce `craftron:curved_led_panel` (or inner/outer 90° corner + multi-segment arc panels supporting horizontal walls N/S/E/W and seamlessly joining adjacent flat `LedPanelBlock` columns) with blockstate, item, block/item models, `en_us`/`id_id` translations, Creative tab entry, loot table, and crafting recipe JSON.
   - Keep existing planar 6-face `LedPanelBlock` screens 100% backwards-compatible (existing worlds open unchanged).
2. **Continuous Strip Topology (`CurvedMultiblockSolver`):**
   - Generalize `MultiblockSolver` from flat `(u, v)` rectangles to an ordered horizontal strip path of columns `(s, v)` across walls/corners/curves, computing each column's 3D quad endpoints, face normal, arc-length segment `ds`, and normalized horizontal UV span `[u0, u1]` (`u = s / totalArcLength`).
   - Enforce `CraftronServerConfig` max strip width / height limits, preserve `SharedDisplayState` / presets / audio settings on split or controller break (`copyPageFrom`), and maintain `RedstoneMode` signal scanning across all member panels.
3. **Curved Renderer, Spatial Bounds & 3D Raycast:**
   - Update `LedPanelBlockEntityRenderer` to emit one quad strip per column segment along the curve/corner using unlit `RenderTypes.text`, continuous fine-pitch `RenderTypes.entityTranslucent` LED grid UVs, and accurate hover cursor placement on curved/angled quads.
   - Update `LedPanelBlockEntity.computeWorldBounds()` (for NeoForge/Fabric frustum culling and `VideotronServer` reach checks) and `ScreenPlacement` (center, nearest-point distance, and `isEntirelyBehind` across all segment corners) for accurate adaptive FPS and spatial audio.
   - Update `VideotronRaycast` to intersect / project 3D hits onto the curved/corner strip segments so hovering, clicking, and scrolling work accurately on angled/corner panels.
4. **Unit Tests & QA Required:**
   - Pure-Java JUnit 5 coverage for `CurvedMultiblockSolver` (straight + 90° inner/outer corner + multi-segment curve UV continuity, right-hand normal orientation, max width/height splitting), `ScreenPlacement` bounds/distance, and `VideotronRaycast` multi-segment projection.
   - Signed off in [`docs/QA_CHECKLIST_M5.md`](QA_CHECKLIST_M5.md) (Sections 1–9).

### Milestone 6 (`v0.6.0`) — Mode B: True Single-Browser Host-Streamed Video & Audio (**GO FOR PHASE 6B**)
> **Full Engineering Specification:** Read [`docs/M6_MODE_B_SPEC.md`](M6_MODE_B_SPEC.md) and [`docs/M6_PHASE_6A_REPORT.md`](M6_PHASE_6A_REPORT.md) §4 before writing any code.

**Execution Sequence (Two-Stage Gate):**
1. **Phase 6A — Pre-Requisite Whole-Page Benchmark Spike (**PASSED ON LINUX & WINDOWS 11 YOUTUBE**):**
   - Verified `720p30` YouTube on Windows 11 (`55%` extra host CPU, `132 ms` latency, `139 MB` viewer RAM, `0` errors over `321 s` with 20% drops) and Linux (`61–64%` CPU).
   - Mandatory empirical mandates folded into [`docs/M6_MODE_B_SPEC.md`](M6_MODE_B_SPEC.md): `http://127.0.0.1:<port>/<token>/` (never `about:blank`), `I420` WebSocket both ways (no `onPaint` on viewer), VP8 `L1T2` + rate-limited keyframe-on-request, and `craftronQuery` Opus audio with host-aligned PTS.
2. **Phase 6B — Full Mode B Implementation (`feat/m6-host-stream` → `v0.6.0`, **READY TO START**):**
   - **Dedicated Secondary TCP Relay (`StreamRelayServer`):** Token-authenticated via MC `CraftronNetwork` (`PROTOCOL_VERSION = "5"`), temporal-layer-first + keyframe-aligned drop-tail ring buffer (`KeyframeRingBuffer`) so slow viewers never stall gameplay ticks or the host, configurable `streamRelayPort` (`25575`), adaptive `720p30 → 480p30 → 480p15` ladder.
   - **Ephemeral Blank Host Profile & Exemption:** `createIsolatedHostSurface(...)` uses a blank `CefRequestContext` (never the host's personal profile) and is exempt from `OFF_SCREEN_PAUSE_DELAY_MS` / `BrowserBudget` eviction while hosting.
   - **Mode A Hybrid Failover & Raw Input Relay:** Host shadows Mode A `(url, mediaTime, playing, scroll)` every 2s so host disconnect/crash triggers seamless `HostElection` handover (`hostEpoch`-fenced) or clean fallback to Mode A. Raw `(u, v)` mouse/wheel/key relay (`RelayInputPayload`) is enabled **only** in Mode B with reach/permission/throttle checks and HUD attribution.
   - **Viewer Spatial & M5 Compatibility:** `ViewerStreamSurface` implements `BrowserSurface`, writing decoded frames to `BrowserFrameBuffer` and spatialized WebAudio through `SpatialAudioCalculator`, preserving M5 curved/corner screens and stereo panning automatically.
   - **Future Post-M6 (`v0.7.0`):** Standalone headless Companion JAR from `browser-core` using the exact same `StreamFrameCodec` + `StreamRelayServer`.

---

## 5. GitHub Workflow & Lead Architect Monitoring Protocol

To keep collaboration crystal-clear between Naufal (PO/QA), Antigravity (Lead Architect), and any other contributing agent:

1. **Sync before starting:**
   ```bash
   git fetch origin
   git checkout develop
   git pull origin develop
   git checkout -b feat/m6-host-stream
   ```
2. **Verify locally before pushing:**
   ```bash
   ./gradlew check build --no-daemon
   ```
3. **Open a Pull Request into `develop`** using the repository's `.github/PULL_REQUEST_TEMPLATE.md`:
   - Prefix PR title with `[M5]` / `[Fix]` etc.
   - Include a **"Handover Notes for Lead Review"** section summarizing design choices, any MC 26.4.1 APIs touched, and test results.
   - Wait for GitHub Actions CI (`Build & Test`) to turn green.
4. **Lead Review & Release Gate:**
   - Antigravity (Lead Architect) reviews the PR via `gh pr view` / `gh pr diff`, approves or requests changes, merges into `develop`, updates `CHANGELOG.md` & `gradle.properties` (`MAJOR.MINOR.PATCH`), merges `develop` → `main`, and tags `vX.Y.Z` to trigger automatic GitHub Release creation for Naufal's Windows QA.

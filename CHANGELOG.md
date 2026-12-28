# Changelog

All notable changes to **Craftron** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project strictly adheres to [Semantic Versioning 2.0.0](https://semver.org/spec/v2.0.0.html) (`MAJOR.MINOR.PATCH`).

---

## [Unreleased]

### Planned
- **Milestone 3 (`0.3.0`):** Distance-based & directional stereo spatial audio, off-screen/distance FPS throttling tuning, and memory budget controls.
- **Milestone 4 (`0.4.0`):** Full multiplayer synchronization enhancements, server domain allow/deny controls, and Redstone power/analog preset switching.
- **Milestone 5 (`0.5.0`):** Curved LED Panels and 90° wrap-around corner Videotrons with continuous UV mapping.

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

[Unreleased]: https://github.com/mnaputra/craftron/compare/v0.2.0...HEAD
[0.2.0]: https://github.com/mnaputra/craftron/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/mnaputra/craftron/releases/tag/v0.1.0

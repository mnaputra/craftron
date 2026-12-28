# Changelog

All notable changes to **Craftron** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project strictly adheres to [Semantic Versioning 2.0.0](https://semver.org/spec/v2.0.0.html) (`MAJOR.MINOR.PATCH`).

---

## [Unreleased]

### Planned
- **Milestone 2 (`0.2.0`):** Direct pointer interaction (raycast click, drag, scroll), in-world keyboard focus mode, and Videotron Remote Controller item.
- **Milestone 3 (`0.3.0`):** Distance-based & directional stereo spatial audio, off-screen/distance FPS throttling, and memory lifecycle optimizations.
- **Milestone 4 (`0.4.0`):** Full multiplayer synchronization, server domain allow/deny controls, and Redstone power/analog preset switching.
- **Milestone 5 (`0.5.0`):** Curved LED Panels and 90° wrap-around corner Videotrons with continuous UV mapping.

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
  - Automatically downloads platform-matched JCEF binaries (Windows x64, Linux x64, macOS) on first launch into `.minecraft/craftron/jcef/` with progress reporting.
- **Videotron Configuration GUI**:
  - Right-click any LED Panel in a Videotron to open the control screen and set the target URL, resolution preset, brightness, and On/Off power state.
  - Synchronizes configuration updates between client and server via vanilla `CustomPacketPayload` networking.
- **Automated Testing & CI/CD**:
  - JUnit 5 test suites covering multiblock topology merging/splitting, frame-buffer BGRA→ABGR conversion, URL sanitization, and browser lifecycle states.
  - GitHub Actions workflow building and verifying Fabric and NeoForge JARs on Java 25.

[Unreleased]: https://github.com/mnaputra/craftron/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/mnaputra/craftron/releases/tag/v0.1.0

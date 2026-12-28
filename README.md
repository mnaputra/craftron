<div align="center">

<img src="common/src/main/resources/assets/craftron/icon.png" alt="Craftron Logo" width="160" height="160" />

# Craftron

**Modern Chromium-Powered LED & Videotron Cinema Displays for Minecraft: Java Edition**

[![Build & Test](https://github.com/mnaputra/craftron/actions/workflows/build.yml/badge.svg)](https://github.com/mnaputra/craftron/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/tag/mnaputra/craftron?label=version&sort=semver&color=0284c7)](https://github.com/mnaputra/craftron/tags)
[![Minecraft](https://img.shields.io/badge/Minecraft-26.4.1-0ea5e9)](https://www.minecraft.net/)
[![Loaders](https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-38bdf8)](#installation)
[![Java](https://img.shields.io/badge/Java-25-0369a1)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-1d4ed8)](LICENSE)

*Turn any wall, floor, or ceiling into a bright, interactive Chromium cinema & LED Videotron — engineered with a clean, decoupled architecture to stay up to date with modern and future Minecraft releases.*

[Overview](#overview) • [Features & Roadmap](#features--roadmap) • [Installation](#installation) • [Building](#building-from-source) • [Credits](#credits)

</div>

---

## Overview

Existing Chromium-in-Minecraft mods have historically lagged behind new Minecraft releases because browser internals, multiblock logic, and rendering glue were tightly coupled. **Craftron** solves this with a strict **4-module architecture**:

```text
craftron/
├── browser-core/   # Pure Java 25 — Chromium OSR via JCEF (jcefmaven 152+), ZERO Minecraft imports
├── common/         # Loader-agnostic Minecraft 26.4.1 mod core (blocks, multiblock solver, GUI, RenderPearl GPU upload)
├── fabric/         # Thin Fabric Loader + Fabric API adapter
└── neoforge/       # Thin NeoForge adapter
```

### Why This Architecture Stays Up to Date
- **Zero JOGL / Swing dependency:** Custom headless off-screen rendering (`CraftronOsrBrowser`) copies BGRA frames directly into a thread-safe `BrowserFrameBuffer` and uploads them via Minecraft 26.4's modern `RenderPearl` GPU texture pipeline.
- **One-line Chromium upgrades:** Bumping `jcefmaven_version` in `gradle.properties` updates Chromium without touching Minecraft code.
- **Fast Minecraft version ports:** Over 90% of mod logic lives in `common` and `browser-core`; loader adapters stay tiny and isolated.

---

## Features & Roadmap

| Milestone | SemVer | Status | Highlights |
| :--- | :---: | :---: | :--- |
| **M1 — Foundation & Live Videotron MVP** | `0.1.0` | **Completed** | 6-direction LED Panel (walls, floors, ceilings), automatic rectangular multiblock merging/splitting, JCEF auto-downloader, live Chromium rendering, URL/Resolution/Power GUI & sync |
| **M2 — Direct Interaction, Remote & Performance** | `0.2.1` | **Completed** | Zero-loop direct GPU upload & dirty rects (smooth 1080p), full multiblock AABB anti-cull, unlit emissive brightness/contrast & LED dot-matrix pixel effect, crosshair hover/click/scroll, live Keyboard Mode & **Videotron Remote** item |
| **M3 — Spatial Audio & Performance** | `0.3.0` | **Released (QA Ready)** | Distance falloff + directional stereo panning, per-screen volume & mute, distance FPS throttling, active Chromium instance budget |
| **M4 — Multiplayer & Redstone Control** | `0.4.0` | Planned | Server domain allow/deny lists, permissions, Redstone power switch & 1–15 analog preset selector |
| **M5 — Curved & Corner Videotrons** | `0.5.0` | Planned | Concave/convex curved LED panels and 90° wrap-around corner Videotrons with seamless UV mapping |

---

## Installation

### Requirements
- **Minecraft: Java Edition `26.4.1`**
- **Java 25** runtime in your Minecraft Launcher
- **Fabric** (`Fabric Loader >= 0.20.1` + `Fabric API 0.170.1+26.4.1`) **or** **NeoForge** (`>= 26.4.1.5-beta`)
- Supported OS for automatic Chromium runtime download: **Windows x64**, **Linux x64/ARM64**, **macOS x64/ARM64**

### Steps
1. Download the JAR for your loader from the [Releases](https://github.com/mnaputra/craftron/releases) page or the latest [GitHub Actions](https://github.com/mnaputra/craftron/actions) build artifact:
   - Fabric: `craftron-fabric-<version>+mc26.4.1.jar`
   - NeoForge: `craftron-neoforge-<version>+mc26.4.1.jar`
2. Drop the `.jar` into your `.minecraft/mods/` folder.
3. Launch Minecraft, craft or take **LED Videotron Panel** from the **Craftron** creative tab, place panels side-by-side, and right-click to set a URL!
4. On first launch, Craftron automatically downloads the platform-matched Chromium/JCEF runtime (~120 MB, one-time) into `.minecraft/craftron/jcef-bundle/` while displaying a live progress bar on the Videotron.

> **Video Codec Note:** Standard JCEF/CEF builds support **VP8, VP9, AV1, Opus, and WebM** (covering YouTube and modern web video out of the box). For proprietary H.264/MP4/DRM streams, `BrowserConfig` supports pointing to a custom local CEF bundle built with `proprietary_codecs`.

### Client Settings
Craftron creates `.minecraft/config/craftron-client.json` on first use (restart the game after editing):

| Key | Default | Range | Meaning |
| :--- | :---: | :---: | :--- |
| `audioRadius` | `24` | `4`–`128` | Distance in blocks at which Videotron audio becomes silent |
| `maxActiveBrowsers` | `8` | `1`–`32` | Maximum number of live Chromium screens; farther ones freeze on their last frame |
| `maxRenderFps` | `30` | `5`–`30` | Frame rate cap of screens up to 1280x720 |
| `maxRenderFpsHighRes` | `24` | `5`–`30` | Frame rate cap of screens above 1280x720 |

---

## Building from Source

```bash
git clone https://github.com/mnaputra/craftron.git
cd craftron
./gradlew check build
```

Output JARs:
- `fabric/build/libs/craftron-fabric-<version>+mc26.4.1.jar`
- `neoforge/build/libs/craftron-neoforge-<version>+mc26.4.1.jar`

---

## Versioning & Branching

Craftron follows **[Semantic Versioning 2.0.0](https://semver.org/)** (`MAJOR.MINOR.PATCH`) and **[Keep a Changelog](CHANGELOG.md)**:
- `main` — Stable tagged releases (`vX.Y.Z`)
- `develop` — Active integration branch
- `feat/*`, `fix/*`, `chore/*` — Short-lived topic branches

See [CONTRIBUTING.md](CONTRIBUTING.md) for branching, commit, and release guidelines, [AGENTS.md](AGENTS.md) and [docs/AGENT_HANDOVER.md](docs/AGENT_HANDOVER.md) for multi-agent continuation & Lead Architect review protocols, and [docs/QA_CHECKLIST_M3.md](docs/QA_CHECKLIST_M3.md) for the Milestone 3 Windows QA checklist.

---

## Credits

- **Naufal ([`mnaputra`](https://github.com/mnaputra))** — Product Owner, Concept & QA Lead
- **Antigravity (Google DeepMind)** — Lead Developer & Software Architect
- **Claude (Anthropic)** — Contributing Developer (AI Collaborator — Milestone 3 spatial audio & performance budgeting)
- **Chromium, CEF, JCEF & `jcefmaven`** — Embedded Chromium engine & Java runtime bindings
- **Fabric, NeoForge & `MultiLoader-Template`** — Multi-loader Minecraft modding ecosystem

Full acknowledgements and third-party license notices are documented in [CREDITS.md](CREDITS.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

## License

Craftron is licensed under the **[MIT License](LICENSE)**.

*NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.*

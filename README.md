<div align="center">

<img src="common/src/main/resources/assets/craftron/icon.png" alt="Craftron Logo" width="152" height="152" />

# Craftron

Chromium-powered LED & Videotron multiblock displays for Minecraft: Java Edition.

[![Build & Test](https://github.com/mnaputra/craftron/actions/workflows/build.yml/badge.svg)](https://github.com/mnaputra/craftron/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/tag/mnaputra/craftron?label=version&sort=semver&color=0284c7)](https://github.com/mnaputra/craftron/tags)
[![Minecraft](https://img.shields.io/badge/Minecraft-26.4.1-0ea5e9)](https://www.minecraft.net/)
[![Loaders](https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-38bdf8)](#installation)
[![Java](https://img.shields.io/badge/Java-25-0369a1)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-1d4ed8)](LICENSE)

**English** · [Bahasa Indonesia](README.id.md)

[Features](#features) · [Controls](#controls) · [Roadmap](#roadmap) · [Installation](#installation) · [Architecture](#architecture--building) · [Credits](#credits)

</div>

---

## Why Craftron

Most web-display mods for Minecraft fall behind when Mojang ships new versions because browser code, rendering, and mod-loader glue are tangled together. Craftron keeps them separate so updating Minecraft or Chromium does not mean rewriting the mod.

- **No JOGL or Swing:** Off-screen Chromium frames go directly from JCEF into a Java buffer and onto Minecraft `26.4.1` textures via `CommandEncoder.writeToTexture`.
- **One-line Chromium bumps:** Updating `jcefmaven_version` in [gradle.properties](gradle.properties) updates the browser engine without touching Minecraft code.
- **Shared core:** Over 90% of the code sits in `browser-core` and `common`, leaving `fabric` and `neoforge` as thin adapters.

---

## Features

| Feature | Details |
| :--- | :--- |
| **6-Way Multiblock Panels** | Place `craftron:led_panel` on walls (N/S/E/W), floors, or ceilings. Adjacent panels facing the same direction merge into one screen automatically. |
| **Curved & Corner Screens** | `craftron:curved_led_panel` bends a screen around 90° corners, along curves, or all the way around a pillar. It shapes itself to fit the panels next to it, and the page runs on without a seam. Sneak while placing for a sharp corner. |
| **Live Chromium Rendering** | Runs real web pages and videos via JCEF `152.0.6` (`640x360`, `1280x720`, `1920x1080`, `1024x1024`, `1680x720`) with unlit rendering, 4 brightness presets, and an optional SMD LED pixel grid. |
| **Direct World Interaction** | Aim at the screen for a live cursor dot, right-click empty-handed to click links or video controls, and scroll pages directly in-world. |
| **Videotron Remote & Typing** | Craft `craftron:videotron_remote` to configure screens from up to 24 blocks away (Back, Forward, Reload, Home, URL, Resolution, Brightness, LED Grid, Volume, Mute, Power) or open unblurred Keyboard Mode to type live. |
| **Spatial Audio** | Volume fades with distance (silent past `audioRadius`) and pans left/right as you turn. Covers iframes too; non-CORS streams still fade by distance without panning. |
| **Adaptive FPS & Browser Budget** | Scales repaint rate by distance (`30` / `15` / `5` / `1` FPS) and limits active Chromium tabs to the nearest screens (`8` by default). Far screens freeze on their last frame and reopen the same page when you walk back. |

| **Watching Together** | Links, play/pause, seeking, speed, and scrolling reach everyone at the screen; late joiners catch up. Ads and login pages stay with the player who sees them. |
| **Redstone Control** | Turn screens on and off with redstone, or pick one of 15 preset pages by signal strength. |

---

## Controls

| Action | Input |
| :--- | :--- |
| Click on the webpage | **Right-click** the front screen face (empty hand) |
| Open Remote GUI (up close) | **Shift + Right-click** a panel (empty hand) |
| Open Remote GUI (up to 24 blocks) | **Right-click** while holding **Videotron Remote** |
| Scroll the webpage | **Scroll wheel** while holding **Videotron Remote** (or **Shift + Scroll**) |
| Live Keyboard Mode | **Shift + Right-click** with **Videotron Remote**, or click **Type** in Remote GUI (`ESC` to exit) |

---

## Roadmap

| Milestone | Version | Status | Scope |
| :--- | :---: | :---: | :--- |
| **M1: Videotron MVP** | `0.1.0` | Done | 6-face multiblock panels, JCEF auto-downloader, URL/resolution/power GUI & sync |
| **M2: Interaction & Remote** | `0.2.1` | Done | Direct GPU upload with dirty rects, anti-cull bounds, brightness LUT, fine LED grid, raycast click/scroll, Keyboard Mode, Remote item |
| **M3: Spatial Audio & Budget** | `0.3.1` | Released | Distance fade & stereo pan, per-screen volume/mute, adaptive FPS, max active browser budget, pause-menu suspend & double-buffered pixels |
| **M4: Multiplayer & Redstone** | `0.4.2` | Released | 2-way URL/playback/scroll sync (Mode A), ad isolation, SSRF & domain rules, permissions, Redstone, 1–15 presets, multi-instance profile lock & unfocused FPS/resource diagnostics |
| **M5: Curved & Corner Screens** | `0.5.2` | Released | Self-fitting curved panel for round/sharp outer corners, inner corners, curves & pillars with one continuous page, accurate hover/click/scroll & crisp resize |
| **M6: Host Streaming (Mode B)** | `0.6.6` | Released (Experimental) | Optional opt-in single-browser VP8/Opus screen-share mode over a dedicated relay port (experimental; disabled by default) |
| **M7: Media Signage & Synced Cinema** | `0.7.0` | Planned | Server-hosted billboards (native image/GIF/slideshow without Chromium + HTTP Range cached video) & lightweight Synced Cinema Web Player (HLS/MP4/Jellyfin/YouTube) |

---

## Installation

### Requirements
- **Minecraft: Java Edition `26.4.1`** with **Java 25**
- **Fabric** (`Fabric Loader >= 0.20.1` + `Fabric API 0.170.1+26.4.1`) or **NeoForge** (`>= 26.4.1.5-beta`)
- **OS:** Windows x64, Linux x64/ARM64, or macOS x64/ARM64

### Setup
1. Grab the JAR for your loader from [Releases](https://github.com/mnaputra/craftron/releases):
   - `craftron-fabric-<version>+mc26.4.1.jar`
   - `craftron-neoforge-<version>+mc26.4.1.jar`
2. Put it in `.minecraft/mods/`.
3. Launch Minecraft, craft or grab **LED Videotron Panel** and **Videotron Remote** from the **Craftron** creative tab, place panels side by side, and right-click with the Remote to open a URL.
4. On first launch, Craftron downloads the matching Chromium/JCEF runtime (~120 MB, once) into `.minecraft/craftron/jcef-bundle/` and shows download progress directly on the screen.

> **Video codecs:** Default JCEF builds play **VP8, VP9, AV1, Opus, and WebM** (which covers YouTube and most web video). To use proprietary H.264/MP4 streams, point `BrowserConfig` to a custom CEF build compiled with `proprietary_codecs`.

### Client Config

Created at `.minecraft/config/craftron-client.json` (restart Minecraft after editing):

| Key | Default | Range | Description |
| :--- | :---: | :---: | :--- |
| `audioRadius` | `24` | `4`–`128` | Distance in blocks where Videotron sound drops to zero |
| `maxActiveBrowsers` | `8` | `1`–`32` | Max number of live Chromium tabs; extra screens pause on their last frame |
| `maxRenderFps` | `30` | `5`–`30` | Frame rate cap of screens up to 1280x720 |
| `maxRenderFpsHighRes` | `24` | `5`–`30` | Frame rate cap of screens above 1280x720 |
| `unfocusedRenderFps` | `15` | `5`–`30` | Frame rate cap of all screens while you use another window |
| `resourceLogSeconds` | `0` | `0`, `10`–`3600` | Seconds between two `[Resources]` lines in `logs/latest.log`; `0` turns them off |

#### If the Game Stutters

- **Do not give the game too much memory.** Java fills what the launcher allows (`-Xmx`) before cleaning up, which leaves too little for Chromium and Windows. 3–4 GB is enough for Minecraft with this mod; two games on one PC need that twice. The log warns when more than half of the computer's memory is allowed.
- Set `resourceLogSeconds` to `30` to see where memory and CPU go. "Java heap used" rising and dropping again is normal. A leak shows as a value that keeps rising after each drop, or as more and more Chromium processes. Chromium's own memory is listed in the Task Manager as `jcef_helper`.
- Lower the screen resolution or `maxRenderFps`, and limit the game's own frame rate in the video settings.

### Server Config

Created at `config/craftron-server.json` on the server, or in `.minecraft` for singleplayer and LAN worlds (restart after editing):

| Key | Default | Description |
| :--- | :---: | :--- |
| `maxScreenWidth` | `24` | Maximum screen width in blocks (`1`–`24`); larger walls become several screens |
| `maxScreenHeight` | `16` | Maximum screen height in blocks (`1`–`16`) |
| `requireOpToEditUrl` | `false` | Only operators may change pages and presets |
| `allowGuestInteraction` | `true` | Whether players who are not operators may control screens at all |
| `blockPrivateNetworks` | `true` | Blocks `localhost`, `127.0.0.1`, LAN addresses, and local names |
| `domainAllowlist` | `[]` | If not empty, only these domains and their subdomains can be opened |
| `domainBlocklist` | `[]` | These domains and their subdomains can never be opened |

Rules look at addresses, not at what they resolve to: a public domain pointing at a private IP is not detected.

---

## Architecture & Building

```text
craftron/
├── browser-core/   # Pure Java 25: headless JCEF off-screen engine, no Minecraft imports
├── common/         # Shared Minecraft 26.4.1 logic: blocks, multiblock math, GUI, GPU upload
├── fabric/         # Fabric entrypoint, registry & packet glue
└── neoforge/       # NeoForge entrypoint, registry & AABB render bounds hook
```

Build and run all unit tests locally (requires JDK 25):

```bash
git clone https://github.com/mnaputra/craftron.git
cd craftron
./gradlew check build --no-daemon
```

Built JARs are written to:
- `fabric/build/libs/craftron-fabric-<version>+mc26.4.1.jar`
- `neoforge/build/libs/craftron-neoforge-<version>+mc26.4.1.jar`

---

## Versioning & Docs

Craftron follows [Semantic Versioning 2.0.0](https://semver.org/) and [Keep a Changelog](CHANGELOG.md):
- `main` holds tagged releases (`vX.Y.Z`)
- `develop` is the active integration branch
- `feat/*` and `fix/*` target `develop` via PRs

More docs: [CONTRIBUTING.md](CONTRIBUTING.md) · [CHANGELOG.md](CHANGELOG.md) · [AGENTS.md](AGENTS.md) · [docs/AGENT_HANDOVER.md](docs/AGENT_HANDOVER.md) · [docs/QA_CHECKLIST_M5.md](docs/QA_CHECKLIST_M5.md) · [docs/M7_MEDIA_AND_CINEMA_ROADMAP.md](docs/M7_MEDIA_AND_CINEMA_ROADMAP.md)

---

## Credits

- **Naufal ([`mnaputra`](https://github.com/mnaputra))** — Product Owner, Concept & QA Lead
- **Antigravity (Google DeepMind)** — Lead Developer & Software Architect
- **Claude (Anthropic)** — Contributing Developer (AI Collaborator: Milestone 3 spatial audio & performance budgeting)
- **Chromium, CEF, JCEF & `jcefmaven`** — Embedded browser engine & Java runtime distribution
- **Fabric, NeoForge & `MultiLoader-Template`** — Multi-loader tooling

See [CREDITS.md](CREDITS.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for full notices.

---

## License

MIT License — see [LICENSE](LICENSE).

*NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.*

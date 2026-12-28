# Credits & Acknowledgements

Craftron is built through collaboration and stands on the shoulders of remarkable open-source communities.

## Core Team

| Role | Contributor | Responsibilities |
| :--- | :--- | :--- |
| **Product Owner, Concept & QA Lead** | **Naufal ([`mnaputra`](https://github.com/mnaputra))** | Mod concept, product direction, feature specification, Windows QA testing, release sign-off |
| **Lead Developer & Architect** | **Antigravity (Google DeepMind)** | Multi-loader architecture, Chromium/JCEF engine integration, Minecraft 26.4.1 implementation, code review, CI/CD & releases |
| **Contributing Developer (AI Collaborator)** | **Claude (Anthropic)** | Multi-agent collaboration via GitHub PRs — Milestone 3 spatial audio, per-screen volume/mute, adaptive FPS & Chromium budgeting |

## Upstream Projects & Open-Source Dependencies

- **[Chromium](https://www.chromium.org/)** — Modern open-source web browser engine powering live Videotron displays.
- **[Chromium Embedded Framework (CEF)](https://github.com/chromiumembedded/cef)** — Maintained by Marshall A. Greenblatt & contributors; provides the embeddable C/C++ off-screen Chromium runtime.
- **[Java Chromium Embedded Framework (JCEF)](https://github.com/chromiumembedded/java-cef)** — Official Java bindings for CEF.
- **[jcefmaven](https://github.com/jcefmaven/jcefmaven)** — Maintained by Fritz Windisch (`me.friwi`); provides continuously updated Maven artifacts and cross-platform native binary installers for JCEF.
- **[MultiLoader-Template](https://github.com/jaredlll08/MultiLoader-Template)** — Created by Jared (`jaredlll08`) & contributors; provides the clean, zero-overhead multi-loader Gradle structure.
- **[Fabric](https://fabricmc.net/)** — Fabric Loader, Fabric API, and Fabric Loom toolchain.
- **[NeoForged](https://neoforged.net/)** — NeoForge mod loader and ModDevGradle toolchain.
- **[LWJGL](https://www.lwjgl.org/)** — OpenGL & OpenAL bindings used by Minecraft.
- **[Mojang Studios](https://www.minecraft.net/)** — Creators of *Minecraft: Java Edition*.

## Inspiration

- **WebDisplays & MCEF** (originally created by `montoyo`, later maintained by the CinemaMod Group) — Inspired the concept of bringing live web displays into Minecraft; Craftron is a clean-room, modular re-architecture designed specifically to stay up to date with modern and future Minecraft releases.

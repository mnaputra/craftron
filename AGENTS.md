# AGENTS.md — Craftron Multi-Agent Engineering Protocol

> **READ THIS FILE FIRST** before modifying any file or creating any branch in `mnaputra/craftron`.
> For full technical details, architecture diagrams, Minecraft 26.4.1 gotchas, and Milestone 3–5 specs, read [`docs/AGENT_HANDOVER.md`](docs/AGENT_HANDOVER.md).

---

## 1. Project Governance & Roles

| Role | Owner | Authority |
| :--- | :--- | :--- |
| **Product Owner & QA Lead** | **Naufal (`mnaputra`)** | Final product direction, Windows 10/11 QA sign-off, release approval |
| **Lead Architect & Lead Script Owner** | **Antigravity (Google DeepMind)** | Architecture authority, PR reviews, `develop` → `main` merges, SemVer tagging & releases |
| **Contributing / Specialist Agents** | Other AI agents / contributors | Implement assigned milestones/fixes on topic branches (`feat/*`, `fix/*`) and submit Pull Requests into `develop` |

---

## 2. Non-Negotiable Architecture Rules

1. **Strict 4-Module Separation:**
   - `browser-core/` — **ZERO** `net.minecraft.*`, `net.fabricmc.*`, or `net.neoforged.*` imports allowed. Pure Java 25 + JCEF (`jcefmaven`).
   - `common/` — **ZERO** Fabric/NeoForge loader-specific imports. Uses vanilla Minecraft `26.4.1` APIs + `CraftronServices.PLATFORM` SPI.
   - `fabric/` & `neoforge/` — Keep loader adapters razor-thin (registration, networking glue, loader-specific renderer extensions only).
2. **No JOGL / Swing Canvas & No JPMS Split Packages:**
   - Never instantiate upstream `CefBrowserOsr` (it breaks headless rendering and requires JOGL). Always use `org.cef.browser.CraftronOsrBrowser` bundled inside `craftron-browser-core`.
3. **Never Break Minecraft `26.4.1` API Invariants:**
   - Uses **Java 25**, deobfuscated Mojang names (`Identifier`, `ValueInput`/`ValueOutput`, `BlockSoundSets`, `LightCoordsUtil.FULL_BRIGHT`, `BuiltInClientRegistries.BLOCK_ENTITY_RENDERER`, `CommandEncoder.writeToTexture`, SDL3 `InputConstants` scancodes, `Minecraft.getInstance().onTextInputFocusChange`).
   - Never replace `CommandEncoder.writeToTexture` with per-pixel `NativeImage.setPixel` loops on the render thread.
4. **Build & Test Gate (Mandatory before every PR):**
   ```bash
   JAVA_HOME=/path/to/jdk-25 ./gradlew check build --no-daemon
   ```
   All 4 modules (`browser-core`, `common`, `fabric`, `neoforge`) and all JUnit 5 tests MUST pass with zero compilation errors.

---

## 3. GitHub Collaboration & Monitoring Protocol (For Other Agents)

So the Lead Architect (Antigravity) and Product Owner (Naufal) can monitor every change transparently via GitHub:

1. **NEVER push directly to `main` or create SemVer tags (`v*`) without Lead/PO sign-off.**
2. **Always branch from `develop`:**
   - Features: `feat/<milestone>-<short-name>` (e.g., `feat/m3-spatial-audio`)
   - Bugfixes: `fix/<issue-or-bug>` (e.g., `fix/youtube-scroll-speed`)
3. **Use Conventional Commits** (`feat(...)`, `fix(...)`, `perf(...)`, `docs(...)`, `test(...)`, `chore(...)`).
4. **Open a Pull Request targeting `develop`** with:
   - Summary of changes & affected modules
   - Exact list of files added/modified
   - Proof that `./gradlew check build` passed (and CI status green)
   - Any new QA test steps to add to `docs/QA_CHECKLIST_*.md`
   - Mention `@mnaputra` and note `[Lead Review Requested]` in the PR title or body so Lead Architect can audit the diff, leave review comments, and merge cleanly.
5. **Communicate progress & blockers via GitHub Issues / PR comments** — keep `CHANGELOG.md` updated under `[Unreleased]` (do not bump `gradle.properties` version until release merge).

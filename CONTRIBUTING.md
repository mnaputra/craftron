# Contributing & Development Standards

Thank you for your interest in contributing to **Craftron**!

## Branching Model

We follow a structured Git workflow:

- **`main`** — Always releasable. Contains tagged Milestone & Production releases (`vX.Y.Z`).
- **`develop`** — Active integration branch for upcoming releases.
- **`feat/<scope>`** — Feature branches branched from `develop` (e.g., `feat/m1-videotron-mvp`, `feat/m2-pointer-input`).
- **`fix/<scope>`** — Bug fix branches branched from `develop` (or `main` for hotfixes).
- **`chore/<scope>`** / **`docs/<scope>`** — Maintenance, CI, or documentation improvements.

## Versioning Policy (Semantic Versioning 2.0.0)

Craftron strictly follows [Semantic Versioning 2.0.0](https://semver.org/):

```text
MAJOR.MINOR.PATCH+mc<MINECRAFT_VERSION>
```

- **Pre-1.0 (`0.MINOR.PATCH`):** Active milestone development prior to feature-complete v1.0.0.
  - Increment `MINOR` (`0.1.0` → `0.2.0`) when completing a milestone or adding new features.
  - Increment `PATCH` (`0.1.0` → `0.1.1`) for QA bug fixes within the same milestone.
- **Stable (`1.0.0+`):**
  - **MAJOR** (`X.0.0`): Breaking changes to world/BlockEntity format, public API, or incompatible protocol changes.
  - **MINOR** (`x.Y.0`): New backward-compatible features (e.g., new LED panel shapes, Redstone modes).
  - **PATCH** (`x.y.Z`): Backward-compatible bug fixes, security patches, and performance fixes.
- **Minecraft Target Metadata:** Build artifacts include `+mc<version>` (e.g., `craftron-fabric-0.1.0+mc26.4.1.jar`) while Git tags use clean SemVer (`v0.1.0`).

## Commit Convention

Use [Conventional Commits](https://www.conventionalcommits.org/):

- `feat(common): add multiblock LED wall topology detector`
- `fix(browser-core): handle BGRA buffer resize without flicker`
- `chore(deps): bump jcefmaven to 152.0.6`
- `docs: update QA checklist for Milestone 1`
- `ci: add GitHub Actions multi-loader build matrix`

## Building Locally

Requirements:
- **JDK 25** (`JAVA_HOME` pointing to JDK 25)
- Internet access for initial Gradle & Minecraft 26.4.1 artifact download

```bash
./gradlew build
```

Built JARs are emitted to:
- `fabric/build/libs/craftron-fabric-<version>+mc<mc>.jar`
- `neoforge/build/libs/craftron-neoforge-<version>+mc<mc>.jar`

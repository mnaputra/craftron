# QA Test Checklist — Milestone 1 (`v0.1.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**QA Status:** Signed off by Naufal (Product Owner & QA Lead), based on the `v0.2.1` build. Direct right-click now clicks the page; the control GUI opens with the Remote or Shift + right-click (see the M2 checklist).

---

## Pre-Flight Check
- [x] Minecraft `26.4.1` running on **Java 25**
- [x] Installed `craftron-fabric-0.1.0+mc26.4.1.jar` (with Fabric API `0.170.1+26.4.1`) **and/or** `craftron-neoforge-0.1.0+mc26.4.1.jar` (with NeoForge `26.4.1.5-beta+`)
- [x] Game boots cleanly to the Title Screen with no mod-loading errors in `logs/latest.log`

---

## Functional Test Cases

### 1. Creative Tab, Item & Crafting
- [x] **Craftron** creative tab appears with the custom LED icon and contains **LED Videotron Panel**
- [x] Item renders properly in inventory and player hand (no missing purple/black texture)
- [x] Crafting recipe works in Survival crafting table (4 Iron Ingots + 4 Glass Panes + 1 Redstone + 1 Glowstone Dust → 4 LED Panels)

### 2. First-Launch Chromium Auto-Download
- [x] Place a single LED Panel on a wall
- [x] Screen initially shows the dark LED grid with a blue progress bar while downloading JCEF binaries into `.minecraft/craftron/jcef-bundle/`
- [x] Once download finishes, `logs/latest.log` logs `[Chromium] READY — Chromium ready` and the screen automatically switches to `https://example.com`
- [x] Restarting Minecraft does **not** re-download the Chromium bundle (loads directly from cache)

### 3. Multiblock Merging, Orientations & Splitting
- [x] Build a **3×2** wall facing **North** — image spans cleanly across all 6 blocks (not mirrored, not upside down)
- [x] Repeat on **South**, **East**, and **West** walls — verify orientation & readability on every side
- [x] Build a **4×2** screen on the **Floor (facing UP)** and on the **Ceiling (facing DOWN)** — verify seamless merge
- [x] Expand an existing 2×2 screen to 3×2 — verify existing URL is preserved
- [x] Break the center block of a 3×1 bar — verify it cleanly splits into two 1×1 screens without ghost textures

### 4. Control GUI & Configuration Sync
- [x] Right-click any panel (including non-controller corner panels) to open **Craftron Videotron Control**
- [x] Change URL (e.g., `wikipedia.org` without `https://`) → click **Apply & Sync** → page navigates smoothly
- [x] Cycle **Resolution** preset (`640x360`, `1280x720`, `1920x1080`, etc.) → screen sharpness updates
- [x] Toggle **Power: OFF** → screen switches to powered-off dark LED matrix; toggle back **ON** → resumes cleanly
- [x] Save & exit world, then re-enter → URL, resolution, power state, and multiblock dimensions persist

### 5. Lifecycle & Stability
- [x] Walk away / unload chunk or exit world → no crash in `logs/latest.log`
- [x] Close Minecraft completely → verify in Windows Task Manager that no zombie `jcef_helper.exe` processes remain running

---

## Reporting Bugs
If you find any issue, open an issue using the **QA Bug Report** template (or paste `logs/latest.log` + screenshot directly in our chat) so it can be fixed before moving to Milestone 2!

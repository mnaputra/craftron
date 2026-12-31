# Milestone 7 Roadmap — Media Signage & Synced Cinema Web Player

> **Status:** Planned (`v0.7.0`)
> **Owner:** Naufal (`mnaputra`) — Product Owner & QA · Antigravity (Google DeepMind) — Lead Architect
> **Related:** [M6_MODE_B_SPEC.md](M6_MODE_B_SPEC.md) · [AGENTS.md](../AGENTS.md) · [CHANGELOG.md](../CHANGELOG.md)

---

## 1. Latar Belakang & Keputusan Arsitektur

Evaluasi QA **Milestone 6 (Mode B — Live Host Streaming)** pada `v0.6.0`–`v0.6.6` menunjukkan batas fisik pendekatan *single-host live encoding*:
- Chromium WebCodecs di Windows jatuh ke *software encode* untuk VP8 sehingga CPU Host cepat jenuh di `1080p`/`1440p`.
- Bandwidth terbebani ganda (Host mengunduh video + encode + upload ke relay, lalu setiap Viewer mengunduh ulang).
- Membuka banyak instance Chromium untuk baliho iklan di satu kota menghabiskan RAM/CPU pemain secara tidak proporsional.

Karena itu, mulai **v0.6.6** Mode B diposisikan sebagai **mode eksperimental opt-in** (khusus kebutuhan *screen-share* interaktif), dan fokus utama Craftron beralih ke **3-Tier Display Architecture** pada **Milestone 7**:

```mermaid
flowchart LR
    A[Craftron Display Modes] --> B["Tier 1: Media Signage (M7A)<br/>Baliho & Iklan"]
    A --> C["Tier 2: Synced Cinema Player (M7B)<br/>Film GB-an & HD"]
    A --> D["Tier 3: Mode B Live Stream (M6 Exp.)<br/>Web Interaktif / Screen Share"]

    B --> B1["Image / Slideshow / GIF / WebP<br/>Native Java → GPU (0 Chromium)"]
    B --> B2["Server Video (MP4/WebM)<br/>HTTP Range + SHA-256 Cache + Clock Sync"]

    C --> C1["Lightweight HTML5 + HLS.js Player<br/>MP4 / .m3u8 / Jellyfin / YouTube"]
    C --> C2["Timestamp & State Sync<br/>0 Host Encode, HW Decode 1080p/1440p"]
```

---

## 2. Rundown Map Milestone 7

| Phase | Target | Komponen Utama | Tujuan & Hasil |
| :--- | :---: | :--- | :--- |
| **7A.1** | `v0.7.0-alpha.1` | Server Media Store & HTTP Range Endpoint | Penyimpanan `craftron-media/` di server dengan validasi MIME/ukuran, izin op-only, proteksi path traversal, dan HTTP Range streaming |
| **7A.2** | `v0.7.0-alpha.2` | Client Local Disk Cache | Cache lokal `.minecraft/craftron/media-cache/` dengan verifikasi SHA-256 & LRU eviction |
| **7A.3** | `v0.7.0-alpha.3` | Native Image / Slideshow / GIF / WebP Renderer | Upload frame langsung ke `CommandEncoder.writeToTexture` tanpa membuka instance Chromium |
| **7A.4** | `v0.7.0-alpha.4` | Deterministic Clock-Synced Video Loop | Sinkronisasi video iklan pendek via jam server tanpa Host |
| **7B.1** | `v0.7.0-beta.1` | Lightweight Synced Cinema Web Player | Halaman player HTML5 + HLS.js (`.m3u8`, MP4 Range, Jellyfin/Plex, YouTube embed) dengan spatial audio penuh |
| **7B.2** | `v0.7.0-beta.2` | Precision Room Sync & Playlist Queue | Sinkronisasi ringan (`url`, `play/pause`, `timestamp`, `playbackRate`, antrean) tanpa re-encode video |
| **7B.3** | `v0.7.0` | Optional Companion Web Controller | Antarmuka web opsional untuk kelola playlist bioskop & upload aset baliho dari browser eksternal |

---

## 3. Detail Spesifikasi

### Phase 7A — Media Signage / Baliho (`v0.7.0-alpha`)

#### 7A.1 Server Media Store & HTTP Range Endpoint
- File disimpan di folder `craftron-media/` pada direktori server (atau world singleplayer).
- **Jangan** mengirim payload media lewat channel Netty Minecraft (batas 1 MB S2C / 32 KB C2S). Sajikan menggunakan endpoint **HTTP Range (`206 Partial Content`)** yang berbagi port relay (`25575`) atau port HTTP media khusus.
- Keamanan & batas:
  - Hanya operator (atau izin khusus) yang dapat mengunggah/menghapus aset.
  - Validasi *magic bytes* MIME (PNG, JPEG, WebP, GIF, MP4, WebM) — tolak ekstensi/isi tidak dikenal.
  - Proteksi *path traversal* (ID aset berbasis hash/slug ter-sanitasi).
  - Kuota per file (`maxMediaFileMb`, default `64`, dapat dinaikkan admin untuk kebutuhan 100–500 MB) dan kuota total (`maxTotalMediaMb`, default `1024`).

#### 7A.2 Client Local Disk Cache
- Disimpan di `.minecraft/craftron/media-cache/`.
- Validasi integritas menggunakan **SHA-256** dari manifest server sehingga pemain tidak mengunduh ulang aset saat *rejoin* atau pindah jarak.
- Menerapkan **LRU eviction** saat ukuran cache melewati `mediaCacheMaxMb` di `craftron-client.json`.

#### 7A.3 Native Image / Slideshow / GIF / WebP Renderer
- Untuk gambar statis, slideshow multi-slide, dan animasi GIF/WebP, **tidak ada instance Chromium yang dibuka**.
- Dekode di worker thread Java lalu unggah langsung melalui `CommandEncoder.writeToTexture` (jalur yang sama dengan M1–M5).
- Target performa: **20+ baliho aktif** dalam satu kota dengan overhead RAM dan CPU minimal.

#### 7A.4 Deterministic Server-Clock Synced Video Loop
- Untuk video iklan pendek (MP4/WebM looping) yang disajikan dari Server Media Store:
  - Posisi putar dihitung deterministik dari jam server:
    `position = (serverTimeMs - startEpochMs) % durationMs`
  - Tidak membutuhkan pemilihan Host, tidak ada *keyframe storm*, dan tidak ada traffic sinkronisasi terus-menerus.

---

### Phase 7B — Craftron Synced Cinema Web Player (`v0.7.0`)

#### 7B.1 Lightweight Cinema Web Player
- Halaman web player internal ringan berbasis HTML5 `<video>` + `HLS.js` yang dapat di-host oleh server Craftron atau layanan companion terpisah.
- Sumber media yang didukung:
  - Stream **HLS (`.m3u8`)**
  - Direct **MP4/WebM** (HTTP Range)
  - URL media server mandiri (**Jellyfin / Plex / Caddy / Nginx**)
  - Embed **YouTube**
- Audio tetap melalui pipeline **Spatial Audio** Craftron (redaman jarak & panning stereo).

#### 7B.2 Precision Room Sync & Playlist Queue
- Menggantikan kebutuhan re-encode live untuk tontonan bersama:
  - Server menyiarkan state ringan: `url`, `playing`, `positionSec`, `playbackRate`, `updatedAtServerMs`, dan daftar antrean (`playlist`).
  - Semua client memanfaatkan **hardware video decode** bawaan Chromium sehingga resolusi **`1080p` / `1440p`** berjalan mulus bahkan di PC kelas menengah.
  - Koreksi drift halus (*playbackRate nudge* untuk drift kecil, *seek* hanya saat drift melewati ambang batas).

#### 7B.3 Optional Companion Web Controller
- Antarmuka web responsif opsional (dilindungi token admin/operator) untuk:
  - Mengelola antrean/playlist layar bioskop tanpa harus membuka GUI Minecraft.
  - Mengunggah dan menata aset gambar/slideshow/video pendek baliho ke `craftron-media/`.

---

## 4. Batasan 4 Modul (`AGENTS.md` Invariants)

| Modul | Tanggung Jawab M7 | Aturan Ketat |
| :--- | :--- | :--- |
| `browser-core/` | HTTP Range media server/client helper, SHA-256 LRU cache, decoder gambar/GIF/WebP murni Java, aset HTML5/HLS Cinema Player | **ZERO** import `net.minecraft.*`, `net.fabricmc.*`, atau `net.neoforged.*` |
| `common/` | Mode tampilan `SIGNAGE` & `CINEMA`, manifest aset & sinkronisasi clock/room, integrasi renderer GPU `CommandEncoder.writeToTexture`, GUI Remote | **ZERO** import loader Fabric/NeoForge |
| `fabric/` | Adapter registrasi & networking tipis | Tetap *razor-thin* |
| `neoforge/` | Adapter registrasi & networking tipis | Tetap *razor-thin* |

---

## 5. Rencana Skema Konfigurasi

### `config/craftron-server.json` (tambahan M7)
| Key | Default | Deskripsi |
| :--- | :---: | :--- |
| `enableMediaSignage` | `true` | Mengaktifkan Server Media Store & endpoint HTTP Range untuk baliho |
| `mediaHttpPort` | `0` | Port HTTP media (`0` = berbagi jalur dengan `streamRelayPort` / port khusus) |
| `maxMediaFileMb` | `64` | Batas ukuran per file media (dapat dinaikkan admin ke `100`–`500` MB) |
| `maxTotalMediaMb` | `1024` | Kuota total folder `craftron-media/` di server |
| `requireOpToUploadMedia` | `true` | Hanya operator yang boleh mengunggah atau menghapus aset media |
| `enableCinemaPlayer` | `true` | Mengaktifkan mode Craftron Synced Cinema Web Player |

### `config/craftron-client.json` (tambahan M7)
| Key | Default | Deskripsi |
| :--- | :---: | :--- |
| `mediaCacheMaxMb` | `512` | Batas ukuran disk cache lokal `.minecraft/craftron/media-cache/` (LRU) |
| `cinemaDriftSeekThresholdSec` | `1.5` | Ambang selisih waktu sebelum player melakukan *seek* keras |

---

## 6. Kriteria Penerimaan & Target QA M7

1. **Baliho Skala Kota (7A.3):** 20+ panel baliho gambar/GIF/slideshow aktif bersamaan dengan **0 instance Chromium** untuk layar signage dan FPS game tetap stabil.
2. **HTTP Range & Cache (7A.1–7A.2):** Upload/akses file media 100 MB tidak pernah melalui paket Netty Minecraft; *rejoin* pemain tidak mengunduh ulang file dengan SHA-256 sama.
3. **Video Loop Sinkron (7A.4):** 2+ client melihat detik iklan yang sama (toleransi < 300 ms) saat join di waktu berbeda tanpa Host.
4. **Bioskop Film HD (7B.1–7B.2):** Stream HLS/MP4 `1080p` berjalan mulus di 2 client lokal dengan CPU jauh lebih rendah dibanding Mode B, *play/pause/seek* sinkron, dan audio spasial berfungsi normal.
5. **Mode B Tetap Kompatibel (Regresi):** Mode B tetap dapat diaktifkan secara *opt-in* sebagai fitur eksperimental tanpa merusak layar Mode A, Signage, maupun Cinema.

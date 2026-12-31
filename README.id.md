<div align="center">

<img src="common/src/main/resources/assets/craftron/icon.png" alt="Logo Craftron" width="152" height="152" />

# Craftron

Layar LED & Videotron multiblock berbasis Chromium untuk Minecraft: Java Edition.

[![Build & Test](https://github.com/mnaputra/craftron/actions/workflows/build.yml/badge.svg)](https://github.com/mnaputra/craftron/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/tag/mnaputra/craftron?label=versi&sort=semver&color=0284c7)](https://github.com/mnaputra/craftron/tags)
[![Minecraft](https://img.shields.io/badge/Minecraft-26.4.1-0ea5e9)](https://www.minecraft.net/)
[![Loaders](https://img.shields.io/badge/Loader-Fabric%20%7C%20NeoForge-38bdf8)](#instalasi)
[![Java](https://img.shields.io/badge/Java-25-0369a1)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/Lisensi-MIT-1d4ed8)](LICENSE)

[English](README.md) · **Bahasa Indonesia**

[Fitur](#fitur-utama) · [Kontrol](#kontrol) · [Roadmap](#roadmap) · [Instalasi](#instalasi) · [Arsitektur](#arsitektur--build) · [Kredit](#kredit)

</div>

---

## Kenapa Craftron Dibuat

Banyak mod browser di Minecraft berhenti terurus setiap kali versi game naik karena kode Chromium, renderer, dan mod loader terikat erat di satu tempat. Craftron memisahkan bagian-bagian itu agar pembaruan versi Minecraft maupun Chromium tidak perlu bongkar ulang dari nol.

- **Tanpa JOGL atau Swing:** Frame Chromium dikirim langsung dari JCEF ke buffer Java lalu diunggah ke tekstur Minecraft `26.4.1` lewat `CommandEncoder.writeToTexture`.
- **Upgrade Chromium cukup satu baris:** Menaikkan `jcefmaven_version` di [gradle.properties](gradle.properties) langsung memperbarui mesin browser tanpa menyentuh kode Minecraft.
- **Satu basis kode inti:** Lebih dari 90% logika berada di `browser-core` dan `common`, sedangkan `fabric` dan `neoforge` hanya berisi adapter tipis.

---

## Fitur Utama

| Fitur | Keterangan |
| :--- | :--- |
| **Panel Multiblock 6 Arah** | Blok `craftron:led_panel` bisa dipasang di dinding (U/S/T/B), lantai, maupun plafon. Panel bersebelahan dengan arah hadap sama otomatis menyatu menjadi satu layar. |
| **Layar Lengkung & Sudut** | `craftron:curved_led_panel` membelokkan layar melewati sudut 90°, sepanjang lengkungan, atau mengelilingi pilar. Bentuknya menyesuaikan sendiri dengan panel di sebelahnya, dan halaman web menyambung tanpa celah. Jongkok saat memasang untuk sudut tajam. |
| **Chromium Langsung di Dunia Game** | Menjalankan halaman web dan video lewat JCEF `152.0.6` (`640x360`, `1280x720`, `1920x1080`, `1024x1024`, `1680x720`) dengan layar unlit yang tetap cerah siang/malam, 4 preset kecerahan, dan opsi grid piksel LED SMD. |
| **Interaksi Langsung** | Arahkan crosshair ke layar untuk memunculkan kursor, klik kanan dengan tangan kosong untuk menekan tombol atau video, dan gulir halaman langsung dari dalam game. |
| **Remote Videotron & Mode Ketik** | Item `craftron:videotron_remote` bekerja dari dekat maupun jarak hingga 24 blok (Kembali, Maju, Muat Ulang, Beranda, URL, Resolusi, Kecerahan, Grid LED, Volume, Bisu, Daya) serta mendukung Mode Keyboard transparan untuk mengetik langsung. |
| **Audio Spasial** | Suara mengecil seiring jarak (senyap melewati `audioRadius`) dan berpindah kiri/kanan sesuai arah hadap pemain. Mendukung iframe; stream lintas-origin tanpa CORS tetap mengecil sesuai jarak tanpa panning stereo. |
| **FPS Adaptif & Batas Browser** | Kecepatan render otomatis turun mengikuti jarak (`30` / `15` / `5` / `1` FPS) dan jumlah tab Chromium aktif dibatasi untuk layar terdekat saja (default `8`). Layar yang jauh membeku di frame terakhir dan membuka halaman yang sama lagi saat didekati. |

| **Nonton Bareng** | Tautan, play/pause, seek, kecepatan, dan scroll sampai ke semua orang di depan layar; yang datang belakangan langsung menyusul. Iklan dan halaman login tetap hanya di pemain yang melihatnya. |
| **Kontrol Redstone** | Nyalakan dan matikan layar dengan redstone, atau pilih satu dari 15 halaman preset lewat kekuatan sinyal. |

---

## Kontrol

| Aksi | Cara Pakai |
| :--- | :--- |
| Klik elemen di halaman web | **Klik kanan** sisi depan layar (tangan kosong) |
| Buka GUI Remote (jarak dekat) | **Shift + Klik kanan** panel (tangan kosong) |
| Buka GUI Remote (hingga 24 blok) | **Klik kanan** sambil memegang **Remote Videotron** |
| Gulir (scroll) halaman web | **Scroll mouse** sambil memegang **Remote Videotron** (atau **Shift + Scroll**) |
| Mode Keyboard langsung | **Shift + Klik kanan** dengan **Remote Videotron**, atau tekan **Ketik** di GUI Remote (`ESC` untuk keluar) |

---

## Roadmap

| Tahap | Versi | Status | Cakupan |
| :--- | :---: | :---: | :--- |
| **M1: Videotron MVP** | `0.1.0` | Selesai | Panel multiblock 6 arah, pengunduh JCEF otomatis, GUI URL/resolusi/daya & sinkronisasi |
| **M2: Interaksi & Remote** | `0.2.1` | Selesai | Upload GPU langsung + dirty rect, anti-culling multiblock, LUT kecerahan, grid LED halus, klik/scroll raycast, Mode Ketik, item Remote |
| **M3: Audio Spasial & Budget** | `0.3.1` | Dirilis | Redaman jarak & stereo pan, volume/mute per layar, FPS adaptif, batas Chromium aktif, jeda menu pause & pixel pipeline double-buffered |
| **M4: Multiplayer & Redstone** | `0.4.2` | Dirilis | Sync URL/video/scroll 2 arah (Mode A), isolasi iklan, proteksi SSRF/domain, hak akses, Redstone, preset 1–15, kunci profil & throttling unfocused/log resource |
| **M5: Layar Lengkung & Sudut** | `0.5.2` | Dirilis | Panel lengkung yang menyesuaikan bentuk sendiri untuk sudut luar bulat/tajam, sudut dalam, lengkungan & pilar, satu halaman menyambung, hover/klik/scroll & resize akurat |
| **M6: Host Streaming (Mode B)** | `0.6.6` | Dirilis (Eksperimental) | Mode opt-in opsional streaming 1 browser VP8/Opus lewat relay port khusus (eksperimental; nonaktif secara default) |
| **M7: Media Signage & Synced Cinema** | `0.7.0` | Rencana | Baliho server-hosted (gambar/GIF/slideshow native tanpa Chromium + video HTTP Range ber-cache) & Synced Cinema Web Player ringan (HLS/MP4/Jellyfin/YouTube) |

---

## Instalasi

### Syarat Sistem
- **Minecraft: Java Edition `26.4.1`** dengan **Java 25**
- **Fabric** (`Fabric Loader >= 0.20.1` + `Fabric API 0.170.1+26.4.1`) atau **NeoForge** (`>= 26.4.1.5-beta`)
- **OS:** Windows x64, Linux x64/ARM64, atau macOS x64/ARM64

### Langkah Pasang
1. Unduh file `.jar` sesuai loader dari halaman [Releases](https://github.com/mnaputra/craftron/releases):
   - `craftron-fabric-<version>+mc26.4.1.jar`
   - `craftron-neoforge-<version>+mc26.4.1.jar`
2. Taruh file `.jar` ke folder `.minecraft/mods/`.
3. Jalankan Minecraft, ambil **Panel LED Videotron** dan **Remote Videotron** dari tab kreatif **Craftron**, susun panel bersebelahan, lalu klik kanan dengan Remote untuk memasukkan URL.
4. Saat pertama kali dipakai, Craftron mengunduh runtime Chromium/JCEF (~120 MB, sekali saja) ke `.minecraft/craftron/jcef-bundle/` sambil menampilkan progres unduhan langsung di layar Videotron.

> **Catatan codec video:** Paket bawaan JCEF mendukung **VP8, VP9, AV1, Opus, dan WebM** (cukup untuk YouTube dan mayoritas video web modern). Untuk memutar stream H.264/MP4 berlisensi khusus, arahkan `BrowserConfig` ke bundle CEF lokal yang dikompilasi dengan `proprietary_codecs`.

### Pengaturan Klien

File dibuat otomatis di `.minecraft/config/craftron-client.json` (restart game setelah diubah):

| Kunci | Default | Rentang | Fungsi |
| :--- | :---: | :---: | :--- |
| `audioRadius` | `24` | `4`–`128` | Jarak maksimal (dalam blok) sebelum suara Videotron senyap total |
| `maxActiveBrowsers` | `8` | `1`–`32` | Jumlah maksimal layar dengan Chromium aktif; selebihnya membeku di frame terakhir |
| `maxRenderFps` | `30` | `5`–`30` | Batas FPS layar hingga 1280x720 |
| `maxRenderFpsHighRes` | `24` | `5`–`30` | Batas FPS layar di atas 1280x720 |
| `unfocusedRenderFps` | `15` | `5`–`30` | Batas FPS semua layar selama Anda memakai jendela lain |
| `resourceLogSeconds` | `0` | `0`, `10`–`3600` | Jeda (detik) antar baris `[Resources]` di `logs/latest.log`; `0` mematikannya |

#### Jika Game Tersendat

- **Jangan memberi game terlalu banyak RAM.** Java memenuhi jatah dari launcher (`-Xmx`) dulu sebelum membersihkannya, sehingga Chromium dan Windows kekurangan. 3–4 GB sudah cukup untuk Minecraft dengan mod ini; dua game di satu PC butuh dua kalinya. Log memberi peringatan jika jatahnya lebih dari separuh RAM komputer.
- Isi `resourceLogSeconds` dengan `30` untuk melihat ke mana RAM dan CPU terpakai. "Java heap used" yang naik lalu turun lagi itu normal. Kebocoran terlihat dari angka yang tetap makin tinggi setelah tiap penurunan, atau proses Chromium yang terus bertambah. RAM milik Chromium terlihat di Task Manager dengan nama `jcef_helper`.
- Turunkan resolusi layar atau `maxRenderFps`, dan batasi FPS game di pengaturan video.

### Pengaturan Server

File dibuat otomatis di `config/craftron-server.json` pada server, atau di `.minecraft` untuk dunia singleplayer dan LAN (restart setelah diubah):

| Kunci | Default | Fungsi |
| :--- | :---: | :--- |
| `maxScreenWidth` | `24` | Lebar layar maksimal dalam blok (`1`–`24`); dinding yang lebih besar menjadi beberapa layar |
| `maxScreenHeight` | `16` | Tinggi layar maksimal dalam blok (`1`–`16`) |
| `requireOpToEditUrl` | `false` | Hanya operator yang boleh mengganti halaman dan preset |
| `allowGuestInteraction` | `true` | Apakah pemain yang bukan operator boleh mengendalikan layar |
| `blockPrivateNetworks` | `true` | Memblokir `localhost`, `127.0.0.1`, alamat LAN, dan nama lokal |
| `domainAllowlist` | `[]` | Jika diisi, hanya domain ini dan subdomainnya yang bisa dibuka |
| `domainBlocklist` | `[]` | Domain ini dan subdomainnya tidak pernah bisa dibuka |

Aturan memeriksa alamatnya, bukan hasil DNS-nya: domain publik yang mengarah ke IP privat tidak terdeteksi.

---

## Arsitektur & Build

```text
craftron/
├── browser-core/   # Java 25 murni: mesin off-screen JCEF tanpa ketergantungan Minecraft
├── common/         # Inti mod Minecraft 26.4.1: blok, hitungan multiblock, GUI, upload GPU
├── fabric/         # Entrypoint, registry, dan adapter jaringan Fabric
└── neoforge/       # Entrypoint, registry, dan hook AABB render bounds NeoForge
```

Kompilasi dari source dan jalankan seluruh unit test (membutuhkan JDK 25):

```bash
git clone https://github.com/mnaputra/craftron.git
cd craftron
./gradlew check build --no-daemon
```

Hasil build tersimpan di:
- `fabric/build/libs/craftron-fabric-<version>+mc26.4.1.jar`
- `neoforge/build/libs/craftron-neoforge-<version>+mc26.4.1.jar`

---

## Versi & Dokumentasi

Craftron mengikuti [Semantic Versioning 2.0.0](https://semver.org/) dan [Keep a Changelog](CHANGELOG.md):
- `main`: branch rilis stabil bertag (`vX.Y.Z`)
- `develop`: branch integrasi utama
- `feat/*` dan `fix/*`: branch fitur/perbaikan yang di-PR ke `develop`

Dokumen terkait: [CONTRIBUTING.md](CONTRIBUTING.md) · [CHANGELOG.md](CHANGELOG.md) · [AGENTS.md](AGENTS.md) · [docs/AGENT_HANDOVER.md](docs/AGENT_HANDOVER.md) · [docs/QA_CHECKLIST_M5.md](docs/QA_CHECKLIST_M5.md) · [docs/M7_MEDIA_AND_CINEMA_ROADMAP.md](docs/M7_MEDIA_AND_CINEMA_ROADMAP.md)

---

## Kredit

- **Naufal ([`mnaputra`](https://github.com/mnaputra))** — Product Owner, Konsep & QA Lead
- **Antigravity (Google DeepMind)** — Lead Developer & Software Architect
- **Claude (Anthropic)** — Contributing Developer (Kolaborator AI: Milestone 3 audio spasial & manajemen performa)
- **Chromium, CEF, JCEF & `jcefmaven`** — Mesin browser tersemat & distribusi runtime Java
- **Fabric, NeoForge & `MultiLoader-Template`** — Ekosistem dan kerangka multi-loader

Daftar lengkap atribusi dan lisensi pihak ketiga ada di [CREDITS.md](CREDITS.md) dan [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

## Lisensi

Dirilis di bawah **[MIT License](LICENSE)**.

*BUKAN PRODUK RESMI MINECRAFT. TIDAK DISETUJUI OLEH ATAU TERKAIT DENGAN MOJANG ATAU MICROSOFT.*

# QA Test Checklist — Milestone 3 (`v0.3.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

Gunakan headphone/speaker stereo. Untuk uji audio, putar video YouTube di Videotron.

---

## 1. Audio Spasial
- [ ] **Jarak:** Berdiri di depan layar → suara penuh; mundur perlahan → suara mengecil halus; lebih dari 24 blok → senyap total
- [ ] **Arah stereo:** Hadapkan badan sehingga layar berada di **kiri** → suara dominan di telinga kiri; layar di **kanan** → dominan di telinga kanan; menghadap layar → seimbang
- [ ] **Pindah video/halaman:** Klik video lain atau ganti URL → volume tetap mengikuti jarak, tanpa suara meledak penuh
- [ ] **Video di dalam iframe:** Buka situs yang menyematkan (embed) player YouTube → suara tetap mengikuti jarak
- [ ] **Slider volume milik situs:** Ubah volume di player YouTube → tetap berfungsi bersama audio spasial

## 2. Volume & Mute di Remote GUI
- [ ] Geser **Volume** ke 50% → **Apply & Sync** → suara mengecil; 0% → senyap
- [ ] Tombol **Audio: ON / MUTED** → mute berfungsi, dan volume kembali seperti semula saat dinyalakan lagi
- [ ] Volume & mute tersimpan setelah keluar-masuk world, dan ikut terbawa saat layar diperbesar
- [ ] World lama dari `v0.2.1` terbuka normal dengan volume 100%
- [ ] **Power: OFF** → suara berhenti; **ON** → suara kembali
- [ ] GUI Remote tampil rapi (tidak ada tombol bertumpuk) pada GUI Scale yang biasa dipakai

## 3. Performa Adaptif
- [ ] Dekat layar (< 16 blok) video mulus; makin jauh (16–40, 40–80 blok) video makin patah-patah tetapi FPS game lebih ringan
- [ ] Lebih dari 80 blok → gambar praktis berhenti; mendekat lagi → video berjalan kembali tanpa reload
- [ ] Membelakangi layar dari dekat > 3 detik → suara tetap terdengar; menoleh kembali → gambar langsung berjalan tanpa reload

## 4. Batas Instance Chromium
- [ ] Pasang 9+ Videotron terpisah → hanya 8 terdekat yang hidup; sisanya membeku di frame terakhir (atau pola standby jika belum pernah hidup)
- [ ] Dekati layar yang membeku → halaman terakhirnya dibuka kembali; layar terjauh gantian membeku
- [ ] Berjalan bolak-balik di antara dua layar berjarak sama → tidak ada reload berulang
- [ ] Ubah `maxActiveBrowsers` menjadi `2` dan `audioRadius` menjadi `48` di `.minecraft/config/craftron-client.json`, lalu restart → kedua nilai berlaku

## 5. Stabilitas
- [ ] Fabric **dan** NeoForge: tidak ada error Craftron baru di `logs/latest.log`
- [ ] Setelah keluar game, tidak ada proses `jcef_helper.exe` yang tertinggal di Task Manager
- [ ] Setelah keluar game, launcher **tidak** membuka console error dan game tertutup dengan exit code `0`

## 6. Regresi Browser Ganda (perbaikan setelah `v0.3.0`)
- [ ] Putar satu video YouTube minimal 5 menit → tidak memuat ulang sendiri dan hanya ada satu suara
- [ ] Ubah volume lewat **Apply & Sync** saat video berjalan → video tidak mengulang dari awal
- [ ] Hancurkan layar, keluar-masuk world, dan pindah dimensi saat video berjalan → suara lama langsung berhenti
- [ ] Klik dan ketik di layar → tidak ada `Exception in thread "AWT-EventQueue-0"` di log

# QA Test Checklist — Milestone 3 (`v0.3.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**Status QA:** Disetujui oleh Naufal (Product Owner & QA Lead) berdasarkan build uji perbaikan browser ganda setelah `v0.3.0` (commit `004a3e2`). Bagian 7 disetujui terpisah untuk perubahan yang dirilis di `v0.3.1`.

Gunakan headphone/speaker stereo. Untuk uji audio, putar video YouTube di Videotron.

---

## 1. Audio Spasial
- [x] **Jarak:** Berdiri di depan layar → suara penuh; mundur perlahan → suara mengecil halus; lebih dari 24 blok → senyap total
- [x] **Arah stereo:** Hadapkan badan sehingga layar berada di **kiri** → suara dominan di telinga kiri; layar di **kanan** → dominan di telinga kanan; menghadap layar → seimbang
- [x] **Pindah video/halaman:** Klik video lain atau ganti URL → volume tetap mengikuti jarak, tanpa suara meledak penuh
- [x] **Video di dalam iframe:** Buka situs yang menyematkan (embed) player YouTube → suara tetap mengikuti jarak
- [x] **Slider volume milik situs:** Ubah volume di player YouTube → tetap berfungsi bersama audio spasial

## 2. Volume & Mute di Remote GUI
- [x] Geser **Volume** ke 50% → **Apply & Sync** → suara mengecil; 0% → senyap
- [x] Tombol **Audio: ON / MUTED** → mute berfungsi, dan volume kembali seperti semula saat dinyalakan lagi
- [x] Volume & mute tersimpan setelah keluar-masuk world, dan ikut terbawa saat layar diperbesar
- [x] World lama dari `v0.2.1` terbuka normal dengan volume 100%
- [x] **Power: OFF** → suara berhenti; **ON** → suara kembali
- [x] GUI Remote tampil rapi (tidak ada tombol bertumpuk) pada GUI Scale yang biasa dipakai

## 3. Performa Adaptif
- [x] Dekat layar (< 16 blok) video mulus; makin jauh (16–40, 40–80 blok) video makin patah-patah tetapi FPS game lebih ringan
- [x] Lebih dari 80 blok → gambar praktis berhenti; mendekat lagi → video berjalan kembali tanpa reload
- [x] Membelakangi layar dari dekat > 3 detik → suara tetap terdengar; menoleh kembali → gambar langsung berjalan tanpa reload

## 4. Batas Instance Chromium
- [x] Pasang 9+ Videotron terpisah → hanya 8 terdekat yang hidup; sisanya membeku di frame terakhir (atau pola standby jika belum pernah hidup)
- [x] Dekati layar yang membeku → halaman terakhirnya dibuka kembali; layar terjauh gantian membeku
- [x] Berjalan bolak-balik di antara dua layar berjarak sama → tidak ada reload berulang
- [x] Ubah `maxActiveBrowsers` menjadi `2` dan `audioRadius` menjadi `48` di `.minecraft/config/craftron-client.json`, lalu restart → kedua nilai berlaku

## 5. Stabilitas
- [x] Fabric **dan** NeoForge: tidak ada error Craftron baru di `logs/latest.log`
- [x] Setelah keluar game, tidak ada proses `jcef_helper.exe` yang tertinggal di Task Manager
- [x] Setelah keluar game, launcher **tidak** membuka console error dan game tertutup dengan exit code `0`

## 6. Regresi Browser Ganda (perbaikan setelah `v0.3.0`)
- [x] Putar satu video YouTube minimal 5 menit → tidak memuat ulang sendiri dan hanya ada satu suara
- [x] Ubah volume lewat **Apply & Sync** saat video berjalan → video tidak mengulang dari awal
- [x] Hancurkan layar, keluar-masuk world, dan pindah dimensi saat video berjalan → suara lama langsung berhenti
- [x] Klik dan ketik di layar → tidak ada `Exception in thread "AWT-EventQueue-0"` di log

## 7. Performa Menu Pause & Resolusi (`v0.3.1`)
- [x] Putar video YouTube di dekat layar, tekan `ESC` → menu langsung terbuka tanpa lag; video dan suaranya berhenti
- [x] Kembali ke game → video lanjut sendiri dari posisi terakhir dan suara tetap mengikuti jarak
- [x] Jeda video lewat player YouTube, buka lalu tutup `ESC` → video tetap terjeda
- [x] Ulangi uji `ESC` di server multiplayer atau dunia LAN → hasilnya sama
- [x] Buka chat, inventory, dan Remote GUI saat video berjalan → video **tidak** berhenti
- [x] Scroll di dalam inventory/chat saat crosshair mengarah ke layar → halaman web tidak ikut bergulir
- [x] Layar `1920x1080` memutar video → FPS game lebih stabil daripada `v0.3.0`; tidak ada bagian gambar yang rusak atau tertinggal
- [x] Ganti resolusi bolak-balik beberapa kali → gambar kembali normal tanpa patah-patah berkepanjangan
- [x] Ganti Brightness lewat **Apply & Sync** di halaman statis → seluruh layar langsung berubah
- [x] Ubah `maxRenderFpsHighRes` menjadi `10` di `craftron-client.json`, lalu restart → video `1920x1080` terlihat lebih patah-patah

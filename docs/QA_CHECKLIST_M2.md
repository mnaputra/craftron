# QA Test Checklist — Milestone 2 & M1 Fixes (`v0.2.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**Status QA:** Disetujui oleh Naufal (Product Owner & QA Lead) berdasarkan build `v0.2.1`.

---

## 1. Verifikasi Perbaikan QA Milestone 1
- [x] **Anti-Unload & Frustum Culling:** Buat Videotron besar (mis. `5x3` atau `6x4`), lalu arahkan kamera ke sisi kanan/atas sehingga pojok kiri-bawah (controller) keluar dari layar — layar **tetap tampil utuh** tanpa hilang
- [x] **Tanpa Reload Saat Menoleh Balik:** Putar kamera membelakangi Videotron selama >15 detik, lalu menoleh kembali — halaman langsung muncul kembali tanpa reload dari awal
- [x] **Performa Resolusi Tinggi (`1920x1080` & preset lain):** Ganti resolusi ke `1920x1080 (Full HD)`, `1680x720 (21:9)`, `1024x1024`, dan `640x360` — pastikan FPS tetap mulus tanpa stutter/lag parah
- [x] **Kecerahan & Kontras:** Layar terlihat lebih terang & kontras tajam dibanding `v0.1.0` (siang maupun malam); uji ganti preset `Brightness: Standard / Vivid / High / Cinema`
- [x] **Efek Titik Pixel LED Videotron:** Uji preset `LED Grid: Off / Subtle / Vivid` — dari dekat tampak efek titik LED SMD Videotron yang rapi

---

## 2. Pengujian Fitur Baru Milestone 2 (Interaksi Langsung & Remote)
- [x] **Item Videotron Remote (`craftron:videotron_remote`):**
  - Muncul di Creative Tab **Craftron** dengan tekstur remote yang jelas (tanpa missing texture)
  - Resep crafting bekerja (3 Iron Ingot + 1 Glass Pane + 1 Redstone Torch)
- [x] **Hover Cursor & Klik Langsung (Tangan Kosong):**
  - Arahkan crosshair ke permukaan depan Videotron → muncul titik kursor kecil bercahaya di atas layar mengikuti arah pandang
  - Klik kanan tangan kosong pada kotak pencarian Google / link / tombol video → klik masuk presisi di posisi kursor
  - Pastikan menaruh panel LED baru (memegang `LED Videotron Panel`) tetap menempatkan blok normal
- [x] **Scroll Halaman Web:**
  - Pegang **Videotron Remote** (atau tahan **Shift** dengan tangan kosong) sambil mengarah ke layar, lalu putar scroll mouse → halaman web bergulir mulus tanpa menggeser slot hotbar
- [x] **Mode Keyboard Langsung (`VideotronKeyboardScreen`):**
  - Klik kanan pada search bar Google (tangan kosong), lalu **Shift + Klik Kanan dengan Remote** (atau klik tombol **Type / Ketik** di GUI Remote)
  - Tampilan transparan muncul di bagian atas tanpa menghalangi Videotron; ketik kalimat, tekan `Backspace`, tombol panah, dan `Enter` → pencarian berjalan live di layar!
  - Tekan `ESC` → keluar kembali ke kontrol permainan normal
- [x] **Toolbar Navigasi Remote GUI:**
  - Klik kanan panel dengan **Videotron Remote** (atau **Shift + Klik Kanan** tangan kosong) → membuka GUI Remote lengkap
  - Uji tombol **< Back**, **Fwd >**, **Reload**, **Home**, serta simpan perubahan **Brightness** & **LED Grid** → tersimpan saat keluar-masuk world

# QA Test Checklist — Milestone 5 (`v0.5.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**Status QA:** Disetujui penuh oleh Naufal (Product Owner & QA Lead) (Bagian 1–8 lolos pada `v0.5.0`, Bagian 9 perbaikan letterbox resize lolos pada `v0.5.1`). Bagian 10–12 (perbaikan sesudahnya) menunggu pengujian.

Blok baru: **Panel LED Videotron Lengkung** (`craftron:curved_led_panel`), di Creative Tab Craftron. Bentuknya dipilih otomatis dari panel di sebelahnya, seperti tangga.

**Contoh susunan (dilihat dari atas; `D` = panel datar, `L` = panel lengkung):**

```text
Sudut luar        Sudut dalam       Cekung bulat      Layar bersayap    Pilar
                  (ruangan)

  D D D L         D D D L           D D D             D D D D           L L
        D               D                 L         L         L         L L
        D               D                   D     L             L
                                            D
penonton di       penonton di       penonton di       penonton di       penonton di
luar, kanan-bawah dalam, kiri-bawah dalam, kiri-bawah bawah             sekeliling
```

Agar sambungan mudah dilihat, buka halaman dengan teks atau gambar lebar, lalu atur **LED Grid: Off**.

---

## 1. Pasang & Bentuk
- [x] Resep: tiga Panel Videotron LED berbentuk L menghasilkan 3 Panel Lengkung; nama dan keterangan item tampil dalam bahasa Indonesia dan Inggris
- [x] **Sudut luar:** tembok datar, panel lengkung di ujungnya, lalu tembok kedua → menjadi satu layar dengan sudut bulat
- [x] Ulangi sambil **jongkok** saat memasang panel sudut → sudutnya tajam
- [x] **Sudut dalam:** dua tembok datar di pojok ruangan, lalu panel lengkung di pojoknya → menjadi satu layar yang menyiku ke dalam
- [x] **Cekung bulat:** seperti gambar di atas → layar melengkung ke dalam
- [x] **Layar bersayap:** dua panel lengkung diagonal di tiap ujung tembok → kedua sayap miring 45° dan menyatu
- [x] **Pilar** 2x2, tinggi 3 → layar mengelilingi pilar; halaman mulai dan berakhir di satu garis
- [x] Pasang panel sudut lebih dulu, baru temboknya; lalu temboknya dulu, baru sudutnya → hasilnya sama
- [x] Panel lengkung di atas atau di bawah panel lengkung lain → bentuknya sama dengan yang di bawahnya atau di atasnya

## 2. Gambar
- [x] Teks dan gambar menyambung di setiap sudut dan lengkungan: tidak ada celah, garis, atau bagian yang berulang
- [x] Grid LED (Subtle dan Vivid) menyambung di sudut dan lengkungan
- [x] Layar tetap cerah di malam hari, dan semua sisi sama terangnya
- [x] Berdiri sangat dekat sehingga hanya satu ujung layar terlihat → layar tidak menghilang
- [x] Sisi belakang dan atas menampilkan casing, bukan halaman web

## 3. Hover, Klik & Scroll
- [x] Titik kursor tepat di bawah crosshair pada bagian datar, sudut, lengkungan, dan sayap miring
- [x] Klik tautan dan tombol video di bagian lengkung → yang ditekan tepat yang ditunjuk
- [x] Scroll dengan Remote di tangan saat menunjuk bagian lengkung → halaman bergulir
- [x] Klik kanan casing di belakang → Remote GUI terbuka, bukan mengklik halaman
- [x] Remote dari jarak jauh (hingga 24 blok) bisa membuka GUI dengan menunjuk bagian mana pun

## 4. Audio
- [x] Berdiri di depan layar sudut lalu berputar → suara berpindah kiri/kanan sesuai posisi layar
- [x] Berdiri di tengah layar cekung atau bersayap → suara terdengar seimbang
- [x] Menjauh dari ujung mana pun → suara mengecil berdasarkan bagian layar yang terdekat

## 5. Bongkar, Pecah & Sambung
Atur dulu URL, volume, dan satu preset yang mudah dikenali.
- [x] Hancurkan panel kiri bawah → sisa layar tetap menampilkan halaman, volume, dan preset yang sama
- [x] Hancurkan semua panel sudut → menjadi dua layar datar dengan halaman yang sama; pasang lagi → kembali satu layar
- [x] Keluar lalu masuk lagi ke dunia → bentuk, halaman, dan pengaturan semua layar tetap sama

## 6. Redstone & Batas Ukuran
- [x] Mode **Power**: tuas di panel paling ujung, di sudut, maupun di sayap menyalakan seluruh layar
- [x] Mode **Presets**: kekuatan sinyal memilih halaman yang benar pada layar lengkung
- [x] `"maxScreenWidth": 6` di `config/craftron-server.json`, restart, lalu pasang layar sudut selebar 9 panel → terbagi menjadi beberapa layar, masing-masing maksimal 6 panel

## 7. Dua Pemain
- [x] Pemain B melihat bentuk dan halaman yang sama, termasuk saat A menambah atau menghancurkan panel
- [x] Klik, jeda, dan scroll oleh A di bagian lengkung → sampai ke B seperti pada layar datar
- [x] B bisa mengklik dari ujung layar yang jauh dari panel kiri bawah

## 8. Regresi
- [x] Dunia lama dari `v0.4.2` terbuka dengan ukuran, halaman, dan pengaturan layar yang sama
- [x] Panel datar di dinding, lantai, dan plafon menyatu, terpecah, dan bisa diklik seperti sebelumnya
- [x] Dua tembok datar yang bertemu di sudut **tanpa** panel lengkung → tetap dua layar terpisah
- [x] Fabric **dan** NeoForge: tidak ada error Craftron baru di `logs/latest.log`, dan game tertutup dengan exit code `0`

## 9. Ganti Resolusi (perbaikan setelah `v0.5.0`)
- [x] Dua klien berdampingan di halaman yang diam (Google): ganti resolusi dari satu klien beberapa kali → layar di klien lain ikut berubah tanpa garis hitam, tanpa perlu mengklik jendelanya
- [x] Ulangi pada layar lengkung atau sudut → sama

## 10. Sisi Belakang (perbaikan setelah `v0.5.0`)
- [ ] Layar bersayap dan cekung bulat dilihat dari belakang dan dari atas → casing menjadi satu dinding tanpa celah, warnanya sama dengan panel di sebelahnya, siang dan malam
- [ ] Layar yang sudah dibangun di `v0.5.0` ikut berubah tanpa dibongkar

## 11. Keluar Game Saat Halaman Terbuka (perbaikan setelah `v0.5.1`)
Di Linux, game kadang macet selamanya saat ditutup. Windows memakai mekanisme yang sama tetapi belum pernah diperiksa, dan macetnya hanya sesekali, jadi ulangi langkah pertama minimal 20 kali.
- [ ] Di dalam dunia dengan halaman yang sudah tampil di layar, tutup jendela game (tombol X atau Alt+F4) → game selalu tertutup dalam beberapa detik dengan exit code `0`, dan tidak ada `javaw.exe` atau `jcef_helper.exe` milik game yang tersisa di Task Manager
- [ ] Ulangi beberapa kali dengan tiga layar menyala, dan dengan menutup game tepat setelah layar dinyalakan (halaman belum tampil) → sama
- [ ] `logs/latest.log` dari semua percobaan tidak berisi `Chromium did not terminate`
- [ ] Jika game macet: sebelum menutup paksa, simpan keluaran `jstack <PID>` (PID `javaw.exe` ada di Task Manager, tab Details) dan lampirkan ke issue

## 12. Profil Browser Baru (perbaikan setelah `v0.5.1`)
Perbaikannya untuk Linux, tetapi Chromium di Windows kini juga dijalankan dengan `--no-first-run`.
- [ ] Windows, folder game yang sudah dipakai: buka dunia → layar menampilkan halaman, dan login situs yang dulu masih tersimpan
- [ ] Windows, tutup game lalu ganti nama folder `craftron/browser-cache` → saat game dibuka lagi, layar tetap menampilkan halaman dan tidak muncul jendela Chromium; setelah itu kembalikan nama foldernya
- [ ] Linux (jika ada), folder game baru → layar menampilkan halaman, tidak macet di pola standby

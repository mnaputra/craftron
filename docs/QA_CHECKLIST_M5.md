# QA Test Checklist — Milestone 5 (`v0.5.0+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**Status QA:** Belum diuji di Windows.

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
- [ ] Resep: tiga Panel Videotron LED berbentuk L menghasilkan 3 Panel Lengkung; nama dan keterangan item tampil dalam bahasa Indonesia dan Inggris
- [ ] **Sudut luar:** tembok datar, panel lengkung di ujungnya, lalu tembok kedua → menjadi satu layar dengan sudut bulat
- [ ] Ulangi sambil **jongkok** saat memasang panel sudut → sudutnya tajam
- [ ] **Sudut dalam:** dua tembok datar di pojok ruangan, lalu panel lengkung di pojoknya → menjadi satu layar yang menyiku ke dalam
- [ ] **Cekung bulat:** seperti gambar di atas → layar melengkung ke dalam
- [ ] **Layar bersayap:** dua panel lengkung diagonal di tiap ujung tembok → kedua sayap miring 45° dan menyatu
- [ ] **Pilar** 2x2, tinggi 3 → layar mengelilingi pilar; halaman mulai dan berakhir di satu garis
- [ ] Pasang panel sudut lebih dulu, baru temboknya; lalu temboknya dulu, baru sudutnya → hasilnya sama
- [ ] Panel lengkung di atas atau di bawah panel lengkung lain → bentuknya sama dengan yang di bawahnya atau di atasnya

## 2. Gambar
- [ ] Teks dan gambar menyambung di setiap sudut dan lengkungan: tidak ada celah, garis, atau bagian yang berulang
- [ ] Grid LED (Subtle dan Vivid) menyambung di sudut dan lengkungan
- [ ] Layar tetap cerah di malam hari, dan semua sisi sama terangnya
- [ ] Berdiri sangat dekat sehingga hanya satu ujung layar terlihat → layar tidak menghilang
- [ ] Sisi belakang dan atas menampilkan casing, bukan halaman web

## 3. Hover, Klik & Scroll
- [ ] Titik kursor tepat di bawah crosshair pada bagian datar, sudut, lengkungan, dan sayap miring
- [ ] Klik tautan dan tombol video di bagian lengkung → yang ditekan tepat yang ditunjuk
- [ ] Scroll dengan Remote di tangan saat menunjuk bagian lengkung → halaman bergulir
- [ ] Klik kanan casing di belakang → Remote GUI terbuka, bukan mengklik halaman
- [ ] Remote dari jarak jauh (hingga 24 blok) bisa membuka GUI dengan menunjuk bagian mana pun

## 4. Audio
- [ ] Berdiri di depan layar sudut lalu berputar → suara berpindah kiri/kanan sesuai posisi layar
- [ ] Berdiri di tengah layar cekung atau bersayap → suara terdengar seimbang
- [ ] Menjauh dari ujung mana pun → suara mengecil berdasarkan bagian layar yang terdekat

## 5. Bongkar, Pecah & Sambung
Atur dulu URL, volume, dan satu preset yang mudah dikenali.
- [ ] Hancurkan panel kiri bawah → sisa layar tetap menampilkan halaman, volume, dan preset yang sama
- [ ] Hancurkan semua panel sudut → menjadi dua layar datar dengan halaman yang sama; pasang lagi → kembali satu layar
- [ ] Keluar lalu masuk lagi ke dunia → bentuk, halaman, dan pengaturan semua layar tetap sama

## 6. Redstone & Batas Ukuran
- [ ] Mode **Power**: tuas di panel paling ujung, di sudut, maupun di sayap menyalakan seluruh layar
- [ ] Mode **Presets**: kekuatan sinyal memilih halaman yang benar pada layar lengkung
- [ ] `"maxScreenWidth": 6` di `config/craftron-server.json`, restart, lalu pasang layar sudut selebar 9 panel → terbagi menjadi beberapa layar, masing-masing maksimal 6 panel

## 7. Dua Pemain
- [ ] Pemain B melihat bentuk dan halaman yang sama, termasuk saat A menambah atau menghancurkan panel
- [ ] Klik, jeda, dan scroll oleh A di bagian lengkung → sampai ke B seperti pada layar datar
- [ ] B bisa mengklik dari ujung layar yang jauh dari panel kiri bawah

## 8. Regresi
- [ ] Dunia lama dari `v0.4.2` terbuka dengan ukuran, halaman, dan pengaturan layar yang sama
- [ ] Panel datar di dinding, lantai, dan plafon menyatu, terpecah, dan bisa diklik seperti sebelumnya
- [ ] Dua tembok datar yang bertemu di sudut **tanpa** panel lengkung → tetap dua layar terpisah
- [ ] Fabric **dan** NeoForge: tidak ada error Craftron baru di `logs/latest.log`, dan game tertutup dengan exit code `0`

## 9. Ganti Resolusi (perbaikan setelah `v0.5.0`)
- [ ] Dua klien berdampingan di halaman yang diam (Google): ganti resolusi dari satu klien beberapa kali → layar di klien lain ikut berubah tanpa garis hitam, tanpa perlu mengklik jendelanya
- [ ] Ulangi pada layar lengkung atau sudut → sama

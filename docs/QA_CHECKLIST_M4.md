# QA Test Checklist — Milestone 4 (`v0.4.0`–`v0.4.2+mc26.4.1`)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)

**Status QA:** Disetujui penuh oleh Naufal (Product Owner & QA Lead) pada rilis **`v0.4.2`** (Bagian 1–9 selesai dan lolos semua).

Bagian 1–4 butuh **dua pemain** (dua akun atau dua komputer) di server atau dunia LAN yang sama. Server dan semua klien harus memakai versi Craftron yang sama. Pemain **A** dan **B** berdiri di depan layar yang sama.

**Cara uji di satu PC:**
1. Klien A: buka dunia, `ESC` → **World Options...** → **LAN: ON** → **Apply Changes**.
2. Klien B: jalankan game sekali lagi dengan **nama pemain lain**, lalu masuk lewat daftar LAN di menu **Multiplayer** (bukan Direct Connect). Pada `v0.4.0`, klien B harus memakai folder game yang berbeda; setelah perbaikan di bagian 8 boleh sama.
3. Tekan `F3 + P` di kedua klien sampai "Pause on lost focus" mati. Jika tidak, video di jendela yang tidak aktif ikut berhenti.

---

## 1. Nonton Bareng
- [x] A membuka video YouTube lewat Remote → layar B membuka video yang sama
- [x] A mengklik video lain langsung di layar → B ikut pindah satu kali, tanpa memuat berulang-ulang
- [x] A menekan jeda → video B berhenti; B menekan putar → video A jalan lagi
- [x] A menggeser posisi video → B pindah ke posisi yang sama (selisih maksimal ±1–2 detik)
- [x] A mengganti kecepatan ke 1,5x → kecepatan B ikut berubah
- [x] A menggulir halaman artikel → posisi halaman B mengikuti
- [x] Tombol **< Back** dan **Fwd >** oleh A → B ikut pindah halaman
- [x] Biarkan video berjalan 5 menit → tidak ada lompatan, jeda, atau muat ulang sendiri
- [x] Biarkan video habis sampai autoplay → A dan B berakhir di video berikutnya yang sama

## 2. Datang Belakangan & Menu Pause
- [x] Video sudah berjalan > 1 menit, lalu B masuk ke server → video B langsung menyusul ke posisi A
- [x] B menjauh sampai chunk layar tidak dimuat, lalu kembali → B menyusul ke posisi A
- [x] B membuka menu `ESC` selama 20 detik → video A tetap berjalan; setelah kembali, B menyusul
- [x] Singleplayer: keluar lalu masuk lagi ke dunia → halaman sama dan video lanjut dari sekitar posisi terakhir
- [x] Tombol **Reload** di Remote → halaman dimuat ulang dan kembali ke posisi video semula

## 3. Isolasi Iklan
- [x] B mendapat iklan YouTube, A tidak → video A tetap berjalan normal
- [x] Iklan B selesai atau dilewati (**Skip**) → B langsung menyusul ke posisi A
- [x] A menekan jeda saat B melihat iklan → iklan B tetap berjalan, lalu video B berhenti setelah iklan selesai

## 4. Halaman Login
- [x] A membuka halaman login Google → muncul pesan bahwa hanya A yang melihatnya, dan layar B tidak berubah
- [x] A kembali ke video atau membuka halaman lain → layar A dan B sama lagi

## 5. Redstone
- [x] Mode **Ignore**: tuas di samping panel tidak berpengaruh
- [x] Mode **Power**: tuas pada panel mana pun menyalakan layar; dilepas → layar mati. Tombol Power di Remote tidak aktif
- [x] **Edit Presets...**: isi preset 1, 5, dan 15 (termasuk lewat **Use Current**), **Save**, buka lagi → isinya tersimpan
- [x] Mode **Presets**: kekuatan sinyal 1, 5, dan 15 menampilkan halaman dengan nomor itu; tanpa sinyal → layar mati
- [x] Sinyal ke nomor yang kosong → layar menyala dan halaman terakhir tetap tampil
- [x] Clock redstone cepat (berkedip) → halaman tidak dimuat ulang terus-menerus
- [x] Keluar-masuk dunia → mode dan semua preset tetap ada

## 6. Aturan Server (`config/craftron-server.json`)
Ubah nilai, lalu restart server. Uji dengan pemain yang **bukan** operator.
- [x] File dibuat otomatis saat server (atau game) pertama kali dijalankan
- [x] Default: membuka `http://localhost`, `http://127.0.0.1`, dan `http://192.168.1.1` → ditolak dengan pesan di chat, layar tidak berubah
- [x] `"requireOpToEditUrl": true` → non-OP yang mengganti URL atau mengklik tautan mendapat pesan dan layarnya kembali ke halaman bersama; jeda dan volume tetap bisa; OP tetap bisa mengganti URL
- [x] `"allowGuestInteraction": false` → non-OP tidak bisa mengubah apa pun; OP tetap bisa
- [x] `"domainAllowlist": ["youtube.com"]` → YouTube bisa dibuka, situs lain ditolak dengan pesan
- [x] `"domainBlocklist": ["tiktok.com"]` → `www.tiktok.com` ditolak, juga saat dibuka lewat tautan di halaman lain
- [x] `"maxScreenWidth": 4` → dinding selebar 8 blok yang baru dipasang menjadi beberapa layar, masing-masing maksimal 4 blok
- [x] `"blockPrivateNetworks": false` → halaman dari jaringan sendiri bisa dibuka

## 7. Regresi
- [x] World lama dari `v0.3.1` terbuka dengan URL, volume, dan pengaturan yang sama
- [x] Hancurkan panel kiri bawah sebuah layar → sisa layar tetap menampilkan halaman yang sama
- [x] Ubah volume lewat **Apply & Sync** saat pemain lain sudah pindah video → halaman tidak kembali ke video lama
- [x] Remote GUI dan layar preset tampil rapi (tidak ada tombol bertumpuk) pada GUI Scale yang biasa dipakai
- [x] Klien `v0.3.1` tidak bisa masuk ke server NeoForge `v0.4.0` (pesan versi tidak cocok)
- [x] Fabric **dan** NeoForge: tidak ada error Craftron baru di `logs/latest.log`, dan game tertutup dengan exit code `0`

## 8. Dua Klien dari Satu Folder Game (perbaikan setelah `v0.4.0`)
- [x] Jalankan dua klien dari versi/folder game yang sama → layar di **kedua** klien menampilkan halaman, tidak macet di pola standby
- [x] Tutup keduanya, lalu buka satu klien → login situs yang dulu masih tersimpan
- [x] Akhiri paksa satu klien lewat Task Manager, lalu buka lagi → layar tampil normal

## 9. Performa & Log Resource (perbaikan setelah `v0.4.1`)
- [x] Buka dunia dengan versi baru → `config/craftron-client.json` lama kini juga berisi `unfocusedRenderFps` dan `resourceLogSeconds`; nilai lain tidak berubah
- [x] `"resourceLogSeconds": 30`, lalu restart → `logs/latest.log` berisi baris `[Resources]` setiap 30 detik; `0` → tidak ada
- [x] RAM di launcher diatur lebih dari separuh RAM komputer → satu peringatan di log saat layar pertama tampil; 4 GB pada komputer 16 GB → tidak ada
- [x] Dua klien berdampingan (pause otomatis dimatikan dengan `F3+P`) → video di jendela yang tidak aktif lebih patah-patah, suaranya tetap lancar, dan kembali mulus begitu jendelanya diklik
- [x] Minimize game saat video diputar → suara tetap jalan; setelah dibuka lagi gambar langsung mengikuti
- [x] Tonton 30 menit, ganti-ganti halaman, dan keluar-masuk dunia → jumlah proses Chromium di log tidak terus bertambah

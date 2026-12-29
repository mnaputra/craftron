# QA Test Checklist — Milestone 6, Phase 6A (Benchmark, tanpa rilis)

**Target:** laptop Windows 10/11 (x64) milik Naufal

**Status QA:** Disetujui penuh oleh Naufal (Product Owner & QA Lead) pada Windows 11 (`v0.5.2`) — **8/8 kriteria Gate PASS** termasuk YouTube `720p30` + uji ketahanan `321 s` (lihat [`M6_PHASE_6A_REPORT.md`](M6_PHASE_6A_REPORT.md)).

Benchmark ini program terpisah, bukan mod. Ia membuka halaman di Chromium, mengubahnya menjadi video VP8 dan suara Opus, mengirimnya ke proses kedua di komputer yang sama, lalu mengukur CPU, memori, dan latency. Tidak ada yang dikirim keluar dari komputer, selain membuka YouTube dan mengunduh Chromium bila perlu.

## Persiapan
- [x] Tutup Minecraft dan browser lain, supaya angkanya tidak tercampur
- [x] Colokkan charger dan pakai mode daya yang biasa dipakai bermain
- [x] Taruh `craftron-stream-bench-<versi>.jar` di folder **Downloads** (jangan di folder `mods`)

## Menjalankan
Buka **Command Prompt** (`cmd`), lalu jalankan:

```bat
cd /d "%USERPROFILE%\Downloads"
```

```bat
"%APPDATA%\.minecraft\runtime\java-runtime-epsilon\windows\java-runtime-epsilon\bin\java.exe" -jar craftron-stream-bench-0.5.2.jar --youtube --chromium="%APPDATA%\.minecraft\versions\NeoForge 26.4.1\craftron\jcef-bundle"
```

- Java yang dipakai adalah Java 25 bawaan launcher. `--chromium` memakai Chromium yang sudah diunduh mod; tanpa opsi itu, benchmark mengunduhnya sendiri ke `Downloads\craftron-bench`.
- Lamanya sekitar 20 menit, termasuk 5 menit uji ketahanan. Biarkan laptop menganggur selama itu. Tidak ada jendela yang terbuka; kemajuannya tampil sebagai teks.
- Suara YouTube dan bunyi *bip* akan terdengar. Volume laptop boleh dikecilkan.

Dari kode sumber, dengan JDK 25:

```bat
gradlew.bat :browser-core:streamBench --args="--youtube"
```

Bila hanya satu bagian yang perlu diulang: `--only=paths`, `pulls`, `streams`, `audio`, `drops`, atau `endurance` (boleh beberapa, dipisah koma).

## Hasil
- [x] Program selesai sendiri dan menulis `craftron-bench\report.md`
- [x] Kirim isi `report.md` ke PR. Isinya hanya jenis prosesor, jumlah memori, versi Windows, dan angka pengukuran; tidak ada nama pengguna atau alamat folder
- [x] Baris **Gate** semuanya **pass**. Bila ada **FAIL** atau `?`, kirim juga teks di Command Prompt
- [x] YouTube ikut terukur (tidak ada catatan "YouTube did not play")

Folder `craftron-bench` boleh dihapus sesudahnya.

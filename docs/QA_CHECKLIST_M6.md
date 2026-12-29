# QA Test Checklist — Milestone 6 (`v0.6.0+mc26.4.1`, Mode B: True Single-Browser Live Stream)

**Target QA Environment:** Windows 10/11 (x64), Java 25, Minecraft `26.4.1` (Fabric & NeoForge)  
**Status QA:** Menunggu pengujian di Windows.

Mode B bersifat **opt-in** oleh pemilik server:
1. Buka `config/craftron-server.json`, ubah `"allowModeBStreaming": true` (default `false`), pastikan port TCP `streamRelayPort` (`25575`) tidak diblokir firewall lokal/LAN, lalu restart dunia/server.
2. Uji dengan **2 klien** (Pemain **A** sebagai Host, Pemain **B** sebagai Viewer) di LAN/server yang sama (ingat `F3 + P` agar "Pause on lost focus" mati di kedua jendela).

---

## 1. Aktivasi Mode B & Profil Terisolasi
- [ ] Saat `"allowModeBStreaming": false`, tombol **Sync: Mode A / Mode B** dan **Take/Yield Host** tidak muncul di Remote GUI
- [ ] Saat `"allowModeBStreaming": true`, buka Remote GUI → muncul tombol **Sync: Mode A (Sinkron)** dan **Ambil Host**
- [ ] Klik **Sync: Mode A** untuk mengaktifkan **Mode B (Live Stream)** → muncul status hijau `LIVE • Host: A • 720p30`
- [ ] Buka `youtube.com` di layar Mode B → browser Host berjalan pada **profil kosong terisolasi** (tidak login ke akun Google/YouTube pribadi milik Pemain A)

## 2. Single-Browser Watch Party & Audio Spasial
- [ ] Pemain A memutar video YouTube `720p30` → Pemain B melihat **frame & iklan yang 100% sama** (tidak ada perbedaan iklan atau drift antar klien) dengan jeda `< 1` detik
- [ ] Suara video terdengar di Pemain B dengan **audio spasial stereo** (menjauh → mengecil, berputar kiri/kanan → suara berpindah kiri/kanan)
- [ ] Pasang layar **lengkung / sudut 90° (M5)** lalu aktifkan Mode B → stream tampil menyambung mulus di sudut/lengkungan beserta grid LED

## 3. Interaksi 2 Arah (Remote Input Relay)
- [ ] Pemain B mengklik tombol Play/Pause, tautan, atau menggambar di web interaktif (mis. Excalidraw / kanvas web) → browser Host merespons langsung dan perubahan terlihat identik di A & B, disertai indikator `"Dikendalikan oleh B"` di layar A
- [ ] Pemain B menggulir (Remote/Shift+Scroll) dan mengetik lewat **Mode Keyboard (`Type`)** → ketikan & scroll masuk ke browser Host
- [ ] Set `"allowModeBRemoteInput": false` di `config/craftron-server.json` & restart → Pemain B tetap menonton stream, tetapi klik/ketikan B tidak diteruskan ke Host

## 4. Pengecualian Host, Handover & Failover Mode A
- [ ] Pemain A membelakangi layar Mode B (`> 5` detik) → stream di layar Pemain B **tetap berjalan lancar** (host tidak terkena jeda off-screen)
- [ ] Pemain B menekan tombol **Ambil Host** → host berpindah ke B dengan URL & posisi video yang sama; klik **Lepas Host** → berpindah kembali ke A
- [ ] Pemain A menutup game (disconnect / Alt+F4) saat sedang hosting → dalam `<= 10` detik, server otomatis memindahkan host ke Pemain B atau kembali mulus ke **Mode A** (`Host keluar — berpindah ke ...` / `kembali ke sinkronisasi Mode A`), layar tetap hidup
- [ ] Uji port relay terblokir (mis. ubah `streamPublicHost` ke alamat yang tidak bisa dihubungi) → Pemain B otomatis jatuh lokal ke **Mode A** dengan pesan actionbar, tanpa lag atau crash Minecraft

## 5. Regresi & Kebersihan Shutdown
- [ ] Layar Mode A tetap berjalan normal seperti `v0.5.2` saat tidak mengaktifkan Mode B
- [ ] Fabric **dan** NeoForge: keluar dari dunia/game menutup `StreamRelayServer` dan worker WebCodecs dengan bersih (`exit code 0`, tidak ada `javaw.exe`/`jcef_helper.exe` tersisa)

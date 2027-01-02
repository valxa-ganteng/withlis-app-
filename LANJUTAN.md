# Withlis — titik simpan (Sabtu, 2 Januari 2027)

Baca ini dulu. Bagian build/rilis di HANDOFF.md masih versi lama (v8.1).

## Aturan dari pemilik
- Setiap perubahan langsung disimpan (commit + push) ke `main`, jangan menumpuk di lokal.
- Santai, bahasa Indonesia, ringkas.

## Yang sudah masuk main
| Bagian | Isi |
|---|---|
| Web `assets/peta.js` (#/peta) | Lokasi berdua, tempat + radius, satelit, Street View, riwayat (lokal), animasi jejak, peringatan ngebut/dekat/baterai |
| Web Pengaturan (tab Kita, hanya APK) | Wishlist latar belakang, lokasi latar belakang (tiap 1/5/15 menit) |
| App `LocationService.java` | Kirim lokasi terenkripsi lewat RPC |
| App `NotifyService.java` | Baca lewat RPC `withlis_get` (select tabel langsung sudah ditolak RLS) |

## Cara rilis (tanpa SDK lokal)
1. Push web `main` dulu (APK membundel web main).
2. Naikkan `versionCode`/`versionName`, push app `main`. GitHub Actions membuat Release `vX.Y`,
   ditandatangani keystore v2 dari secret. Jangan ganti keystore.
3. Unduh APK dari Release, hitung sha256, isi `apk`, `apkUrl`, `apkSha256` di `version.json` web.
4. Setiap file web berubah: naikkan cache `sw.js`, `web`, dan hash di `webSha256`.

## Enkripsi peta
AES-GCM, kunci PBKDF2-SHA256 200000 putaran, salt `withlis-peta|<kode>`, sandi diisi user di dua HP.
Data di baris sync: `locs[idAnggota] = {enc, at}`, `places[] = {id, enc, updatedAt}`.

## Belum dites
Peta asli (ubin), server Supabase asli, HP fisik, izin "sepanjang waktu", layanan latar setelah restart.

## Yang bisa dikerjakan berikutnya
1. Tes di dua HP, perbaiki yang error.
2. Peringatan tiba/ngebut/dekat saat app tertutup (sekarang hanya saat terbuka).
3. Laporan tidur/harian dari ell-ubill (di sana juga belum jadi).
4. Kode pairing `KITA-XXX` mudah ditebak: perpanjang (perlu migrasi, tanya pemilik).

## v9.1 — permintaan pemilik (2 Jan 04:57)
1. Peta jadi tab ke-4 (Wishlist · Patungan · Peta · Kita), langsung terbuka.
2. Layar penuh: bar atas & bawah transparan mengikuti latar.
3. Foto profil GIF tampil di peta dan tersinkron.
4. Semua fitur peta ell-ubill dibawa. Rilis APK baru.

## Aturan catatan (dari pemilik, 2 Jan 05:07)
- Setiap selesai satu kerjaan, ATAU pemilik bilang "limit": langsung tulis catatan di file ini
  (apa yang beres, apa yang belum, langkah berikutnya), lalu commit + push ke `main`.
- Sesi baru: baca file ini dulu, lanjutkan dari sini.

## v9.2 (2 Jan pagi) — latar & pindah tab
- Latar goyang: efek miring HP dihapus, animasi geser latar foto dihapus, partikel tidak diacak ulang saat tinggi layar berubah.
- Kotak & tersendat: bola `.aurora` (blur besar) disembunyikan, blur nav bawah dihapus.
- Peta tidak dimuat ulang tiap pindah tab (disembunyikan saja).
- Kartu "Peta Berdua" di tab Kita dihapus (sudah ada tab Peta).
- Peta buram: pemilik bilang biarkan dulu.
- APK v9.2 sudah rilis (GitHub Release) dan version.json sudah menunjuk ke sana.
- Belum dites di HP fisik; tunggu laporan pemilik apakah goyang/kotak/tersendat sudah hilang.
- Masih terbuka: kode pairing `KITA-XXX` mudah ditebak (tanya pemilik sebelum migrasi).

## v9.3 (2 Jan 05:2x) — layout peta berdua ala video pemilik
Yang dibuat, semua di `assets/peta.js` (ditulis ulang, ikon & warna Withlis, tanpa premium):
- `#/peta`: peta penuh, dua avatar + garis jarak, "Bersama selama", tombol Lokasi/Wishlist/Patungan/Kita.
- `#/peta/lokasi`: panel geser (status, alamat, Perlindungan, Tampilan Jalan, Sejarah, Tidur, Harian, Riwayat).
- Halaman: lapisan, aman, cepat, dekat, tempat, tambah, tidur, harian, sejarah (putar ulang), izin, notif.
- Dites di browser dengan data tiruan. BELUM di HP fisik / dua HP.
Belum ada: peringatan saat app tertutup, deteksi gerak/tidur otomatis, riwayat pasangan saat app tertutup.
Database: tidak diubah. `withlis_save` menolak data > 65536 byte, padahal upload GIF profil boleh 500 KB
(`assets/app.js`) → kalau dipakai, sinkron bisa gagal total. Tunggu keputusan pemilik.
- APK v9.3 sudah rilis dan version.json menunjuk ke sana.

## v9.4 (2 Jan ~05:50) — ikon, warna panel, peta, baterai/jaringan
- Pemilik bilang ikon di peta jelek/aneh dan warnanya norak: semua ikon/emoji UI di `peta.js` jadi SVG garis sendiri; kotak pastel dihapus (netral + aksen tema); latar panel ikut latar app.
- Peta: ubin jalan pindah ke Esri World_Street_Map (tanpa API key), cadangan OpenStreetMap kalau gagal.
- Baterai & jaringan dibaca dari Android (`deviceStatus`, dan `net` ikut dikirim LocationService).
- Cek sinkron (dari rekaman layar pemilik, 05:35): ruang baru 1 anggota & 1 lokasi → HP pasangan belum gabung. Proyek & publishable key Supabase di app sudah cocok.
- Dites di browser dengan data tiruan; ubin peta dan HP fisik BELUM dites.
- Langkah berikutnya: pasang v9.4 di dua HP, gabung kode pairing yang sama, sandi peta sama, nyalakan bagikan lokasi.
Tambahan permintaan (05:43), masuk v9.4 juga:
- Panel: nama WiFi, nama operator, ikon dicas (berkedip) & baterai lemah (merah). Kode: `DeviceStatus.java`.
- Lebih real-time: kirim tiap 30 dtk / geser 10 m, cas/jaringan berubah terkirim ±10 dtk; latar belakang default 1 menit (tetap harus nyalakan Mode Lanjutan).
- Kedua HP harus update ke v9.4. Nama WiFi butuh izin lokasi + GPS nyala.
- APK v9.4 sudah rilis dan version.json menunjuk ke sana.

## v9.5 (2 Jan ~06:00) — tampilan ikut video referensi pemilik + izin wajib
- `peta.js`: tema terang, ikon berwarna (gambar sendiri), kotak pastel, panel bisa digeser (kecil/setengah/penuh), tukar profil di header, halaman Peta/Perlindungan/Tempat/Kecepatan ikut tata letak referensi. Fitur tidak ditambah.
- `assets/izin.js` + `permStatus/askPerm/openPermSettings`: di APK wajib kamera, mikrofon, notifikasi, lokasi, lokasi sepanjang waktu, bebas penghemat baterai. Tidak bisa dilewati. "Mulai otomatis" MIUI hanya tombol (tidak bisa dicek).
- Dites di browser dengan data tiruan; HP fisik BELUM.

## v9.7 (2 Jan siang) — update otomatis tidak pernah jalan
- `Updater.copy()` memanggil `md.update` padahal `md` null saat membaca version.json, jadi NPE dan tertelan `catch`. Sekarang dicek dulu.
- HP dengan v9.6 ke bawah harus pasang v9.7 manual sekali; setelah itu update web/APK otomatis.
- Belum dites di HP fisik.

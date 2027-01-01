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

# Withlis — Android App (WebView shell)

Aplikasi Android resmi untuk **Withlis** — bucket list berdua. Shell WebView tipis yang
memuat PWA Withlis (bundel lokal `assets/www`, hasil build) plus jembatan native:

- **Share intent** — terima link dari menu *Bagikan* TikTok / Instagram / YouTube / Maps
  (`ACTION_SEND`, `text/plain` + `image/*`) → langsung masuk form **Tambah**, di-parse
  otomatis, lalu **diparse & disimpan sendiri** (judul, caption, video bersih, lokasi).
  Link yang sama tidak disimpan dua kali.
- **Toast native + kembali ke home** — `WithlisNative.toast(msg)` dan
  `WithlisNative.shareDone(title)` dipakai web setelah share berhasil.
- **Share aman** — intent ditahan sampai halaman web siap (`pageReady`), lalu dikirim
  tepat satu kali (`intent.setAction(null)` setelah diproses).
- **Resolve link pendek** — `WithlisNative.resolveUrl(url, cbId)` mengikuti redirect
  (`vm.tiktok.com`, `instagram.com/share/...`) lalu callback `window.__withlisResolve`.
- **Widget** — `WithlisNative.updateWidget(json)` menyimpan ringkasan wishlist untuk
  home-screen widget; `onWidgetAction("add")` membuka form Tambah.
- **Ikon** — foto berdua (dari `assets/icon-512.png` + `icon-maskable-1024.png`) di semua
  densitas `mipmap-*` + adaptive icon (`mipmap-anydpi-v26`).
- **Notifikasi HP** — `NotifyService` (foreground service `dataSync`) memantau baris
  Supabase tiap 10 detik dan mengirim notifikasi native saat pasangan menambah
  wishlist / catatan / tabungan / tanggal spesial. Snapshot pembanding diperbarui
  dari web lewat `WithlisNative.watchSnapshot(json)` supaya aksi sendiri tidak
  memicu notifikasi. `WithlisNative.notify(title, body, url)` untuk notifikasi
  langsung; `watch(code, url, key, notifyOn)` / `unwatch()` mengatur service;
  `notifPermission()` / `requestNotifPermission()` untuk izin Android 13+.
  BootReceiver menyalakan lagi service setelah HP restart.

Versi: **v10.3** (versionCode `1030`, versionName `10.3`), minSdk 24, targetSdk 34.

Telepon WebView/WebRTC (v3.7) memakai profil pasangan yang sama, mendukung suara
dua arah, video dua arah, bisu, speaker, kamera mati/balik, dan izin Android.
Kontrol media tersedia sejak tahap menelepon; nada incoming/ringback memakai
kode Web Audio sendiri dan berhenti saat panggilan diangkat atau ditutup.
Layar panggilan dan halaman full-screen menggunakan immersive mode; system bar disembunyikan
saat full-screen dan navigation bar pada halaman biasa mengikuti warna latar aktual.

## Build

Butuh JDK 17+ dan Android SDK (platform 34, build-tools 34.0.0).

```bash
export ANDROID_HOME=/opt/android-sdk
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

### Bundel web di dalam APK

PWA Withlis (folder `../web`) **otomatis disalin** ke `app/src/main/assets/www/`
setiap build (task Gradle `syncWebAssets`). App memuat `file:///android_asset/www/index.html`
dan jatuh ke situs GitHub Pages hanya kalau bundel lokal tidak ada.

Artinya: rilis APK selalu berisi versi web terbaru, tanpa menunggu deploy GitHub Pages.
Kalau web-nya diubah, rebuild APK (`./gradlew assembleRelease`) — tidak perlu push dulu.

Catatan: service worker hanya aktif diorigin `http(s)`, jadi di dalam APK (origin `file://`)
cache offline ditangani oleh WebView, bukan service worker.

Debug build: `./gradlew assembleDebug`.

Keystore release (v2) tidak disimpan di repo. GitHub Actions mengambilnya dari secret
`WITHLIS_KEYSTORE_B64`, `WITHLIS_STORE_PASS`, dan `WITHLIS_KEY_PASS`. Jangan ganti keystore,
karena APK dengan tanda tangan beda tidak bisa menimpa yang sudah terpasang.

## Lokasi latar belakang

`LocationService` mengirim lokasi terenkripsi lewat RPC `withlis_loc`, yang hanya mengubah
`locs[id]` sehingga data pasangan tidak tertimpa. Fungsi itu harus dipasang sekali:
jalankan `supabase/lokasi_atomik.sql` di Supabase → SQL Editor. Sebelum dipasang, app memakai
cara lama (`withlis_get` lalu `withlis_save`) yang masih bisa menimpa perubahan pasangan.

Aksesnya sama dengan `withlis_save`: siapa pun yang punya publishable key dan kode pairing
bisa menulis. Kode pairing harus diperlakukan sebagai rahasia.

## Notifikasi pasangan (v10.3)

- Judul memakai nama profil pasangan; pesan bisa dibalas langsung dari notifikasi.
- Muncul melayang dan di layar kunci. Layar izin wajib membuka pengaturannya sekali.
- Pasangan tiba/pergi dari tempat tersimpan dikabarkan walau app ditutup. Syaratnya kedua HP
  menyalakan bagikan lokasi. Antara jam 00.00 dan 06.00 bisa telat sampai 5 menit.

## Struktur

```
settings.gradle.kts / build.gradle.kts / gradle.properties
gradlew, gradlew.bat, gradle/wrapper/
app/
  build.gradle.kts
  src/main/
    AndroidManifest.xml
    java/com/withlis/app/MainActivity.java
    res/
      mipmap-*/ic_launcher*.png          # ikon semua densitas
      mipmap-anydpi-v26/ic_launcher*.xml # adaptive icon
      values/strings.xml, colors.xml, themes.xml
supabase/lokasi_atomik.sql               # fungsi simpan lokasi
```

## Rilis

1. Push web (`valxa-ganteng/withlis-`) `main` dulu, karena APK membundel web itu.
2. Naikkan `versionCode`/`versionName`, lalu push ke `main`. GitHub Actions membuat Release `vX.Y`.
3. Isi `apk`, `apkUrl`, `apkSha256` di `version.json` repo web.

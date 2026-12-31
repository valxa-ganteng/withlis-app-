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

Versi: **v3.7.2** (versionCode `372`, versionName `3.7.2`), minSdk 24, targetSdk 34.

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

Keystore release ada di `withlis-release.jks` (alias `withlis`, password default
`withlis2026`; override lewat env `WITHLIS_STORE_PASS` / `WITHLIS_KEY_PASS`).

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
withlis-release.jks                      # signing key (jangan dipublikasikan sembarangan)
```

## Rilis

APK di-upload ke GitHub Releases repo ini dan repo web
(`valxa-ganteng/withlis-`). Tag rilis berikutnya: `v3.7.2`.

## Ubah URL web

`MainActivity.WEB_URL` — ganti ke `file:///android_asset/www/index.html` kalau ingin
membundel PWA di dalam APK (salin isi repo web ke `app/src/main/assets/www/`).

# Withlis — Android App (WebView shell)

Aplikasi Android resmi untuk **Withlis** — bucket list berdua. Shell WebView tipis yang
memuat PWA Withlis (`https://valxa-ganteng.github.io/withlis-/`) plus jembatan native:

- **Share intent** — terima link dari menu *Bagikan* TikTok / Instagram / YouTube / Maps
  (`ACTION_SEND`, `text/plain` + `image/*`) → langsung masuk form **Tambah** dan
  di-parse otomatis (`window.WithlisOnShare` / `localStorage["withlis.share.pending"]`).
- **Resolve link pendek** — `WithlisNative.resolveUrl(url, cbId)` mengikuti redirect
  (`vm.tiktok.com`, `instagram.com/share/...`) lalu callback `window.__withlisResolve`.
- **Widget** — `WithlisNative.updateWidget(json)` menyimpan ringkasan wishlist untuk
  home-screen widget; `onWidgetAction("add")` membuka form Tambah.
- **Ikon** — foto berdua (dari `assets/icon-512.png` + `icon-maskable-1024.png`) di semua
  densitas `mipmap-*` + adaptive icon (`mipmap-anydpi-v26`).

Versi: **v2.3** (versionCode `230`, versionName `2.3`), minSdk 24, targetSdk 34.

## Build

Butuh JDK 17+ dan Android SDK (platform 34, build-tools 34.0.0).

```bash
export ANDROID_HOME=/opt/android-sdk
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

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
(`valxa-ganteng/withlis-`). Tag: `v2.3`.

## Ubah URL web

`MainActivity.WEB_URL` — ganti ke `file:///android_asset/www/index.html` kalau ingin
membundel PWA di dalam APK (salin isi repo web ke `app/src/main/assets/www/`).

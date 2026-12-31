# Aturan kerja untuk agent — Withlis (Android app)

Baca `HANDOFF.md` di `/workspace/withlis-v8/` sebelum mengubah apa pun.

## 1. JANGAN sentuh database Supabase production

- Project: `https://yurrdewwffpptssxjqba.supabase.co`
- RLS ketat sudah aktif; semua akses data lewat **RPC**, bukan tabel langsung.
- **Dilarang**: `schema.sql` ulang, `ALTER`/`DROP` policy, matikan RLS, ganti
  publishable key, ubah format kode pairing (`Sync.join`).
- Aplikasi ini tidak punya akses database sendiri — ia memuat web bundle yang sama.

## 2. Komponen yang sudah stabil — jangan dirombak

| File | Aturan |
|---|---|
| `app/src/main/assets/page-theme.js` | sampling piksel canvas `#bg` (top/bottom) → `setPageBarColor(value, dark, full, topHex, botHex)`; jangan hapus argumen 5 itu |
| `app/src/main/java/com/withlis/app/MainActivity.java` | `setPageBarColor` overload 5-arg, `isTrustedOrigin` (file:// → `calledFromPage()`), `onPermissionRequest`, `OVER_SCROLL_IF_CONTENT_SCROLLS` — wajib tetap |
| `app/src/main/call/call.js` | versi native; di-overwrite ke `assets/www/assets/call.js` saat build — edit keduanya kalau ubah telepon |
| `app/src/main/assets/www/*` | cermin dari repo web — sinkronkan dari web, jangan edit langsung tanpa update web |
| `app/build.gradle.kts` | signing hanya dari `~/.withlis/keystore.properties` (keystore v2) |

## 3. Build APK

```bash
cd app   # root repo app
export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/root/.sdkman/candidates/java/current
export PATH=$JAVA_HOME/bin:$PATH
echo "sdk.dir=/opt/android-sdk" > local.properties
mv /root/.gradle/init.gradle /root/.gradle/init.gradle.disabled 2>/dev/null || true
./gradlew assembleRelease --no-daemon
# app/build/outputs/apk/release/app-release.apk
```

- Naikkan `versionCode`/`versionName` di `app/build.gradle.kts` tiap rilis.
- Verifikasi `apksigner verify --print-certs` → cert SHA-256 harus sama dengan v8.0
  (`5A:B0:D7:7A:...:87:19:C9`). Keystore beda = APK tidak bisa update langsung.
- Salin APK ke `web/apk/withlis-vX.Y.apk`, regenerasi `version.json` (web +1), push repo web.
- `init.gradle` yang rusak (typo `mavelCentral()`) sudah di-backup ke `init.gradle.bak`;
  jangan aktifkan lagi apa adanya.

## 4. Push repo app

Token di sandbox **tidak punya scope `workflow`** → push ditolak karena ada
`.github/workflows/apk.yml`. Alternatif: buat patch (`git diff` → `commit-app-vX.Y.patch`)
dan serahkan ke user untuk di-push dari mesin yang punya scope, atau lewat GitHub UI.

## 5. Bahasa

User berbahasa Indonesia santai. Ringkas, pakai tabel, langsung ke inti.
Verifikasi live sebelum menyatakan selesai.

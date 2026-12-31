# HANDOFF — Withlis (dokumentasi titik jeda v8.1)

Ini catatan untuk agent berikutnya yang mau melanjutkan kerja di Withlis.
Semuanya sudah di-commit/rilis; tidak ada perubahan setengah jadi.

## 1. Identitas repo & lokasi kerja

| Repo | Path lokal (sandbox) | Remote | Branch |
|---|---|---|---|
| Web / PWA | `/root/.codebuddy/artifact/gh/web` | `github.com/valxa-ganteng/withlis-` | `main` |
| Android app | `/root/.codebuddy/artifact/gh/app` | `github.com/valxa-ganteng/withlis-app-` | `main` |
| Deliverables | `/workspace/withlis-v8/` | — (untuk user) | — |

- Web terakhir di-push: commit `7b0f7e1` (v8.1, `web 353`).
- App: commit v8.0 `54dfdc4`, v8.1 ada di atasnya. **Belum ter-push** karena token
  tidak punya scope `workflow` (lihat §5).
- Deliverables di `/workspace/withlis-v8/`: `withlis-v8.1.apk`, `CHANGELOG-v8.1.md`,
  `commit-app-v8.1.patch`, `commit-app-v8.patch`, `version.json`, `README.md`, `rilis.sh`.

## 2. Build & rilis (resep yang sudah terbukti)

Build APK (wajib, `init.gradle` yang rusak harus dinonaktifkan dulu):

```bash
cd /root/.codebuddy/artifact/gh/app
export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/root/.sdkman/candidates/java/current
export PATH=$JAVA_HOME/bin:$PATH
echo "sdk.dir=/opt/android-sdk" > local.properties
mv /root/.gradle/init.gradle /root/.gradle/init.gradle.disabled 2>/dev/null || true
./gradlew assembleRelease --no-daemon
# hasil: app/build/outputs/apk/release/app-release.apk
```

- Version dinaikkan di `app/build.gradle.kts` (`versionCode`/`versionName`).
- Aset web di-bundle ke `app/src/main/assets/www/` — **salin dulu** file web yang
  berubah (index.html, assets/*.js, sw.js) ke sana sebelum build. `call.js` native ada di
  `app/src/main/call/call.js` dan di-overwrite ke `assets/www/assets/call.js` saat build.
- Naikkan cache SW di `sw.js` (`withlis-vNN` → `+1`) tiap rilis web.
- Salin APK ke `web/apk/withlis-vX.Y.apk`, lalu regenerasi `version.json` (script python
  ada di riwayat; field: `web`, `apk`, `apkUrl`, `apkSha256`, `webSha256{}`, `notes`).
- Commit + push repo **web** (satu-satunya yang bisa di-push dari sini):

```bash
cd /root/.codebuddy/artifact/gh/web
git add -A && git commit -m "..." 
git push https://x-access-token:<PAT>@github.com/valxa-ganteng/withlis-.git main
```

- Verifikasi live setelah ±45 detik:
  `curl -s "https://valxa-ganteng.github.io/withlis-/version.json"` —
  `web`/`apk` naik, `apkSha256` cocok dengan `sha256sum` APK yang diunduh.

## 3. Yang TIDAK boleh diubah / harus dilindungi

### a. Supabase (data & keamanan) — JANGAN sentuh tanpa alasan kuat

- Project: `https://yurrdewwffpptssxjqba.supabase.co`
- **RLS ketat sudah aktif & terverifikasi**:
  - `select` langsung ke tabel → `[]` (deny semua)
  - semua akses data lewat **RPC** (`supabase/rls_ketat.sql`), bukan tabel langsung
  - `delete`/`insert` langsung dari anon key → ditolak
- **Jangan** menjalankan `supabase/schema.sql` ulang di production, jangan `ALTER` policy,
  jangan matikan RLS, jangan ganti kunci publishable.
- Semua query di `assets/sync.js` / `assets/auth.js` HARUS lewat RPC / helper yang sudah
  ada. Kalau nambah data baru, ikuti pola RPC yang sama.
- Kode pairing & data user **tidak ikut terhapus** saat uninstall APK — data di Supabase.
  Sinkronisasi = `Sync.join(code)` menggabungkan data lokal + remote.
- Publishable key ada di `assets/sync.js` (window.WITHLIS_SUPABASE). Jangan dirotasi.

### b. Kode yang sudah stabil (jangan dirombak sembarangan)

| Area | File | Alasan |
|---|---|---|
| Injeksi tema bar | `app/src/main/assets/page-theme.js` | sampling piksel canvas `#bg` → native; kalau dihapus bar kembali gelap |
| Bridge native | `MainActivity.java` (`setPageBarColor` 5 arg, `isTrustedOrigin`, `onPermissionRequest`) | izin mic/kamera + warna bar bergantung ini |
| Scroll lock | `assets/app.js` — `openModal`/`closeModal` + MutationObserver `#modal-root` | memperbaiki bug "Patungan nggak bisa digeser"; jangan hapus observer |
| Telepon | `app/src/main/call/call.js` + `assets/call.js` | versi native menimpa versi web di bundle; edit keduanya kalau mengubah |
| Service worker | `sw.js` | cache `withlis-v23`; wajib naik tiap deploy |
| Signing | `~/.withlis/keystore.properties` + `withlis-release-v2.jks` | signer v2 = kunci auto-update; jangan pakai keystore lain (APK jadi nggak bisa update) |

## 4. Alur kerja agent berikutnya (checklist)

1. Baca `git log --oneline -5` di kedua repo — pastikan tidak ada perubahan liar.
2. Kalau mengubah kode: edit di `web/` dulu (sumber), lalu **salin** ke `app/.../assets/www/`
   untuk file web yang ikut dibundle.
3. Naikkan versi: `build.gradle.kts` + `sw.js` + `version.json` (`web` +1).
4. Build APK, uji minimal:
   - `node -e 'new Function(require("fs").readFileSync("assets/app.js","utf8"))'` (syntax)
   - headless Chromium: buka `index.html`, cek semua tab tanpa error, scroll Patungan
   - `apksigner verify --print-certs` → cert sama dengan v8.0 (SHA-256 `5A:B0:D7:7A:…:C9`)
5. Commit + push web, tunggu, curl `version.json`, cek hash live.
6. Tulis patch app (`commit-app-vX.Y.patch`) + update `CHANGELOG`/`README` di
   `/workspace/withlis-v8/`, lalu `present_files`.

## 5. Yang masih terbuka / butuh perhatian user

- **Push repo app belum bisa dari sandbox** — PAT tidak punya scope `workflow`
  (commit menyentuh `.github/workflows/apk.yml`). User harus push dari mesin yang punya
  scope itu, atau lewat GitHub UI. Patch tersedia: `commit-app-v8.1.patch` (v8.0→v8.1)
  dan `commit-app-v8.patch` (v3.7→v8.0). Sudah dites `git apply --check` bersih.
- **PAT** `github_pat_11CY4SSFQ…` sempat dipakai — user disarankan **revoke** di
  GitHub → Settings → Developer settings → Personal access tokens.
- `~/.gradle/init.gradle` rusak (typo `mavelCentral()`); sudah backup ke
  `init.gradle.bak` dan di-disable. Jangan aktifkan lagi apa adanya.
- Belum diverifikasi di HP fisik: izin mic (dialog izin harusnya sudah muncul sekarang),
  scroll Patungan, bar mengikuti latar bokeh/hujan/sinar. Minta user lapor kalau masih nggak.

## 6. Konteks rilis saat ini

- `version.json` live: `web 353`, `apk 810`
- APK: `https://valxa-ganteng.github.io/withlis-/apk/withlis-v8.1.apk`
- SHA-256: `851c5961cf94c694237c3a5731d8c1a252a04ad96e213bfdb1ac7bd5ec59dcb7`
- Signer: keystore v2 (sama dengan v8.0 → update langsung tanpa uninstall)
- Versi: `versionName 8.1` / `versionCode 810`, minSdk 24 / targetSdk 34, Java 17

## 7. Bahasa & gaya

User berbahasa Indonesia santai ("bro"). Ringkas, pakai tabel, langsung ke inti;
kerjakan sendiri hal-hal teknis, jangan banyak tanya balik kecuali butuh keputusan.
Selalu verifikasi hasil secara live sebelum bilang "selesai".

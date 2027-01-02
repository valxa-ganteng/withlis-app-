package com.withlis.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/* Update otomatis, dibaca dari version.json di repo web:
   - "web" naik  -> tampilan baru diunduh, tanpa install.
   - "apk" naik  -> APK baru diunduh, pengguna tinggal ketuk Install.

   version.json juga memuat daftar SHA-256:
     "apkSha256": "<64 hex>"  dan  "webSha256": { "index.html": "<64 hex>", ... }
   APK hanya mau dipasang kalau SHA-256-nya cocok DAN sertifikat penanda
   tangannya sama dengan aplikasi yang sedang terpasang. Kalau tidak lolos,
   file dibuang dan tidak ditawarkan. Web update hanya menyalin file yang
   terdaftar di "webSha256" dan hash-nya cocok. */
class Updater {

    private static final String INFO_URL = "https://raw.githubusercontent.com/valxa-ganteng/withlis-/main/version.json";
    private static final String ZIP_URL = "https://codeload.github.com/valxa-ganteng/withlis-/zip/refs/heads/main";
    private static final String APK_PREFIX = "https://github.com/valxa-ganteng/withlis-app-/releases/download/";
    private static final String APK_PAGES = "https://valxa-ganteng.github.io/withlis-/apk/";

    private final Activity activity;
    private final WebView web;
    private final SharedPreferences prefs;
    private boolean busy = false;
    private boolean asking = false;
    private boolean warned = false;

    Updater(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
        this.prefs = activity.getSharedPreferences("withlis_update", Context.MODE_PRIVATE);
    }

    private File dir(int version) {
        return new File(activity.getFilesDir(), "web-" + version);
    }

    boolean isUpdateUrl(String url) {
        return url.startsWith(Uri.fromFile(activity.getFilesDir()).toString() + "/web-");
    }

    /* Alamat tampilan hasil update, atau null kalau pakai bawaan APK. */
    String webUrl() {
        int v = prefs.getInt("web", 0);
        if (v <= bundledVersion()) return null;
        // pernah dimuat tapi gagal jalan: buang, kembali ke bawaan
        if (prefs.getBoolean("booting", false)) {
            prefs.edit().remove("web").remove("booting").apply();
            return null;
        }
        File index = new File(dir(v), "index.html");
        if (!index.isFile()) return null;
        prefs.edit().putBoolean("booting", true).apply();
        return Uri.fromFile(index).toString();
    }

    void webReady() {
        prefs.edit().putBoolean("booting", false).apply();
    }

    private int bundledVersion() {
        try (InputStream in = activity.getAssets().open("www/version.json")) {
            return new JSONObject(text(in)).getInt("web");
        } catch (Exception e) {
            return 0;
        }
    }

    private int apkVersion() {
        try {
            return (int) PackageInfoCompat.getLongVersionCode(activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0));
        } catch (Exception e) {
            // gagal baca ≠ paling baru: pakai 0 supaya update tetap bisa jalan
            return 0;
        }
    }

    void check() {
        if (busy || asking) return;
        busy = true;
        new Thread(() -> {
            try {
                JSONObject info;
                try (InputStream in = open(INFO_URL + "?t=" + System.currentTimeMillis())) {
                    info = new JSONObject(text(in));
                }
                String notes = info.optString("notes", "");
                String apkUrl = info.optString("apkUrl", "");
                String apkSha = info.optString("apkSha256", "").toLowerCase(Locale.ROOT);
                boolean apkUrlOk = apkUrl.startsWith(APK_PREFIX) || apkUrl.startsWith(APK_PAGES);
                File apk = null;
                if (info.optInt("apk") > apkVersion() && apkUrlOk && apkSha.length() == 64) {
                    try {
                        apk = downloadApk(apkUrl, apkSha);
                    } catch (Exception ignored) {
                        // dilaporkan di bawah; update tampilan tetap dicoba
                    }
                    if (apk == null) warnApkFailed();
                }
                if (apk != null) {
                    File ready = apk;
                    ask("Update Withlis siap", notes, "Install", () -> install(ready));
                } else {
                    int v = info.optInt("web");
                    JSONObject webSha = info.optJSONObject("webSha256");
                    if (v > Math.max(bundledVersion(), prefs.getInt("web", 0)) && webSha != null) {
                        downloadWeb(v, webSha);
                        ask("Ada yang baru di Withlis", notes, "Pakai sekarang", () -> {
                            String url = webUrl();
                            if (url != null) web.loadUrl(url + "?native=1");
                        });
                    }
                }
            } catch (Exception ignored) {
                // offline atau rilis belum siap: coba lagi saat dibuka berikutnya
            } finally {
                busy = false;
            }
        }).start();
    }

    private void warnApkFailed() {
        if (warned) return;
        warned = true;
        activity.runOnUiThread(() -> Toast.makeText(activity,
                "Update aplikasi gagal diunduh atau diverifikasi", Toast.LENGTH_LONG).show());
    }

    private void ask(String title, String notes, String yes, Runnable action) {
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || asking) return;
            asking = true;
            new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(notes)
                    .setPositiveButton(yes, (d, w) -> action.run())
                    .setNegativeButton("Nanti", null)
                    .setOnDismissListener(d -> asking = false)
                    .show();
        });
    }

    /* Hanya file yang tercantum di manifest "webSha256" (dan hash-nya cocok)
       yang disimpan; file lain di zip diabaikan. */
    private void downloadWeb(int version, JSONObject manifest) throws Exception {
        File target = dir(version);
        File staging = new File(activity.getCacheDir(), "web-staging-" + version);
        deleteRecursively(staging);
        staging.mkdirs();
        String root = staging.getCanonicalPath() + File.separator;
        int ok = 0;
        try (ZipInputStream zip = new ZipInputStream(open(ZIP_URL))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                int slash = e.getName().indexOf('/');
                if (e.isDirectory() || slash < 0) continue;
                String rel = e.getName().substring(slash + 1);
                String want = manifest.optString(rel, "").toLowerCase(Locale.ROOT);
                if (want.length() != 64) continue; // hanya file terdaftar di manifest
                File out = new File(staging, rel);
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("path");
                out.getParentFile().mkdirs();
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                try (OutputStream os = new FileOutputStream(out)) {
                    copy(zip, os, md);
                }
                if (!hex(md.digest()).equals(want)) throw new IOException("hash beda: " + rel);
                ok++;
            }
        }
        if (ok < manifest.length()) throw new IOException("manifest tidak lengkap");
        File index = new File(staging, "index.html");
        if (!index.isFile()) throw new IOException("tanpa index");
        deleteRecursively(target);
        if (!staging.renameTo(target)) throw new IOException("rename");
        prefs.edit().putInt("web", version).putBoolean("booting", false).apply();
    }

    /* Unduh + verifikasi APK. Null kalau hash / tanda tangan tidak cocok. */
    private File downloadApk(String url, String sha256) throws Exception {
        File folder = new File(activity.getCacheDir(), "update");
        folder.mkdirs();
        File part = new File(folder, "withlis.part");
        File apk = new File(folder, "withlis.apk");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = open(url); OutputStream os = new FileOutputStream(part)) {
            copy(in, os, md);
        }
        if (!hex(md.digest()).equals(sha256)) {
            deleteRecursively(part);
            return null;
        }
        //noinspection ResultOfMethodCallIgnored
        apk.delete();
        if (!part.renameTo(apk)) throw new IOException("rename");
        if (!signedBySelf(apk)) {
            deleteRecursively(apk);
            return null;
        }
        return apk;
    }

    /* APK harus satu package, versionCode lebih tinggi, dan ditandatangani
       sertifikat yang sama dengan app terpasang. */
    private boolean signedBySelf(File apk) {
        try {
            PackageManager pm = activity.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo fresh = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (fresh == null || !activity.getPackageName().equals(fresh.packageName)) return false;
            PackageInfo self = pm.getPackageInfo(activity.getPackageName(), flags);
            if (PackageInfoCompat.getLongVersionCode(fresh) <= PackageInfoCompat.getLongVersionCode(self)) return false;
            String a = signerPrint(self), b = signerPrint(fresh);
            return a != null && a.equals(b);
        } catch (Exception e) {
            return false;
        }
    }

    private static String signerPrint(PackageInfo info) throws Exception {
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo si = info.signingInfo;
            if (si == null) return null;
            sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
        } else {
            sigs = info.signatures;
        }
        if (sigs == null || sigs.length == 0) return null;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (Signature s : sigs) sb.append(hex(md.digest(s.toByteArray()))).append(';');
        return sb.toString();
    }

    private void install(File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".update", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(activity, "Update gagal dibuka", Toast.LENGTH_LONG).show();
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) for (File k : kids) deleteRecursively(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static InputStream open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c.getInputStream();
    }

    private static void copy(InputStream in, OutputStream out, MessageDigest md) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (md != null) md.update(buf, 0, n);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        return sb.toString();
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        MessageDigest noMd = null;
        copy(in, b, noMd);
        return b.toString("UTF-8");
    }
}

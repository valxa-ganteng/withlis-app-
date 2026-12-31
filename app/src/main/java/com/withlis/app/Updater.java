package com.withlis.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/* Update otomatis, dibaca dari version.json di repo web:
   - "web" naik  -> tampilan baru diunduh, tanpa install.
   - "apk" naik  -> APK baru diunduh, pengguna tinggal ketuk Install. */
class Updater {

    private static final String INFO_URL = "https://raw.githubusercontent.com/valxa-ganteng/withlis-/main/version.json";
    private static final String ZIP_URL = "https://codeload.github.com/valxa-ganteng/withlis-/zip/refs/heads/main";
    private static final String APK_PREFIX = "https://github.com/valxa-ganteng/withlis-app-/releases/download/";

    private final Activity activity;
    private final WebView web;
    private final SharedPreferences prefs;
    private boolean busy = false;
    private boolean asking = false;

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
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return Integer.MAX_VALUE;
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
                if (info.optInt("apk") > apkVersion() && apkUrl.startsWith(APK_PREFIX)) {
                    File apk = downloadApk(apkUrl);
                    ask("Update Withlis siap", notes, "Install", () -> install(apk));
                } else {
                    int v = info.optInt("web");
                    if (v > Math.max(bundledVersion(), prefs.getInt("web", 0))) {
                        downloadWeb(v);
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

    private void downloadWeb(int version) throws Exception {
        File target = dir(version);
        String root = target.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(open(ZIP_URL))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                int slash = e.getName().indexOf('/');
                if (e.isDirectory() || slash < 0) continue;
                File out = new File(target, e.getName().substring(slash + 1));
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("path");
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    copy(zip, os);
                }
            }
        }
        try (InputStream in = new FileInputStream(new File(target, "version.json"))) {
            if (new JSONObject(text(in)).getInt("web") < version) throw new IOException("lama");
        }
        prefs.edit().putInt("web", version).putBoolean("booting", false).apply();
    }

    private File downloadApk(String url) throws Exception {
        File folder = new File(activity.getCacheDir(), "update");
        folder.mkdirs();
        File part = new File(folder, "withlis.part");
        File apk = new File(folder, "withlis.apk");
        try (InputStream in = open(url); OutputStream os = new FileOutputStream(part)) {
            copy(in, os);
        }
        apk.delete();
        if (!part.renameTo(apk)) throw new IOException("rename");
        return apk;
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

    private static InputStream open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c.getInputStream();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        copy(in, b);
        return b.toString("UTF-8");
    }
}

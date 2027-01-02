package com.withlis.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Base64;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Kirim lokasi ke pasangan saat app ditutup. Hanya jalan kalau dinyalakan
 * di Pengaturan, dan selalu menampilkan notifikasi tetap. Lokasi dienkripsi
 * dengan kunci yang sama seperti assets/peta.js (AES-GCM).
 */
public class LocationService extends Service implements LocationListener {

    public static final String PREFS = "withlis_loc";
    private static final int ID = 1002;
    private HandlerThread thread;
    private long lastSent = 0;

    static boolean allowed(Context c) {
        return ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /* Nyalakan atau matikan sesuai pengaturan yang tersimpan. */
    static void start(Context c) {
        try {
            Intent i = new Intent(c, LocationService.class);
            if (!c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("on", false) || !allowed(c)) {
                c.stopService(i);
                return;
            }
            ContextCompat.startForegroundService(c, i);
        } catch (Exception ignored) {}
    }

    @SuppressLint("MissingPermission")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            NotifyService.ensureChannels(this);
            PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new NotificationCompat.Builder(this, NotifyService.CH_SERVICE)
                    .setSmallIcon(R.drawable.ic_stat_withlis)
                    .setContentTitle("Lokasi dibagikan ke pasangan")
                    .setContentText("Matikan kapan saja di Pengaturan Withlis")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .setSilent(true)
                    .build();
            ServiceCompat.startForeground(this, ID, n,
                    Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : 0);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!sp.getBoolean("on", false) || !allowed(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (thread == null) {
            thread = new HandlerThread("withlis-loc");
            thread.start();
        }
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        long every = Math.max(1, sp.getInt("menit", 5)) * 60000L;
        lm.removeUpdates(this);
        lastSent = 0;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try { lm.requestLocationUpdates(p, every, 0, this, thread.getLooper()); } catch (Exception ignored) {}
        }
        return START_STICKY;
    }

    @Override
    public void onLocationChanged(Location l) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        long now = android.os.SystemClock.elapsedRealtime();
        // dua penyedia (GPS + jaringan) jangan sampai mengirim dobel
        if (lastSent != 0 && now - lastSent < Math.max(1, sp.getInt("menit", 5)) * 50000L) return;
        lastSent = now;
        try { send(sp, l); } catch (Exception ignored) { lastSent = 0; }
    }

    private void send(SharedPreferences sp, Location l) throws Exception {
        String code = sp.getString("code", ""), id = sp.getString("id", ""), key = sp.getString("key", "");
        if (code.isEmpty() || id.isEmpty() || key.isEmpty()) return;

        double kmj = l.hasSpeed() ? l.getSpeed() * 3.6 : 0;
        JSONObject point = new JSONObject().put("lat", l.getLatitude()).put("lng", l.getLongitude())
                .put("kmj", kmj < 2 ? 0 : Math.round(kmj));
        DeviceStatus.put(this, point);

        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Base64.decode(key, Base64.DEFAULT), "AES"), new GCMParameterSpec(128, iv));
        String enc = Base64.encodeToString(iv, Base64.NO_WRAP) + "."
                + Base64.encodeToString(c.doFinal(point.toString().getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject loc = new JSONObject().put("enc", enc).put("at", iso.format(new Date()));

        // ubah lokasi sendiri saja, supaya perubahan pasangan tidak tertimpa
        try {
            String hasil = rpc("withlis_loc", new JSONObject().put("p_code", code).put("p_id", id).put("p_loc", loc));
            // false = ditolak server: anggap gagal, supaya dicoba lagi di pembaruan berikutnya
            if (!"true".equals(hasil.trim())) throw new java.io.IOException("withlis_loc ditolak");
            return;
        } catch (java.io.FileNotFoundException belumAda) {
            // supabase/lokasi_atomik.sql belum dijalankan: pakai cara lama
        }

        JSONArray rows = new JSONArray(rpc("withlis_get", new JSONObject().put("p_code", code)));
        if (rows.length() == 0) return; // ruang belum dibuat oleh app
        JSONObject data = rows.getJSONObject(0).getJSONObject("data");
        JSONObject locs = data.optJSONObject("locs");
        if (locs == null) locs = new JSONObject();
        locs.put(id, loc);
        data.put("locs", locs);
        rpc("withlis_save", new JSONObject().put("p_code", code).put("p_data", data));
    }

    private String rpc(String fn, JSONObject body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(NotifyService.SUPABASE_URL + "/rest/v1/rpc/" + fn).openConnection();
        try {
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(9000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("apikey", NotifyService.SUPABASE_KEY);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = conn.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int status = conn.getResponseCode();
            if (status == 404) throw new java.io.FileNotFoundException(fn);
            if (status / 100 != 2) throw new java.io.IOException("rpc " + fn);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) bytes.write(buf, 0, n);
            }
            return bytes.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    @Override
    public void onDestroy() {
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignored) {}
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}

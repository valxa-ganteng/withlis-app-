package com.withlis.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Service latar belakang: memantau baris sync Supabase milik pasangan dan
 * mengirim notifikasi HP saat ada wishlist / catatan / tabungan / tanggal baru.
 *
 * Snapshot pembanding disimpan di SharedPreferences ("withlis_watch" /
 * "watch_snap") dan ikut diperbarui oleh halaman web lewat jembatan
 * WithlisNative.watchSnapshot() setiap kali ada perubahan dari HP ini,
 * jadi aksi sendiri tidak memicu notifikasi.
 */
public class NotifyService extends Service {

    public static final String PREFS = "withlis_watch";
    public static final String CH_SERVICE = "withlis_service";
    public static final String CH_UPDATES = "withlis_updates";
    /* Server Supabase Withlis — TIDAK diambil dari web / SharedPreferences,
       supaya halaman tidak bisa menyuruh service ini membaca URL lain. */
    public static final String SUPABASE_URL = "https://yurrdewwffpptssxjqba.supabase.co";
    public static final String SUPABASE_KEY = "sb_publishable_EBf9F5GCr_j0x8bkj6m0hA_QxQ5wBZB";
    /* Interval polling adaptif supaya hemat baterai + kuota Supabase:
       cepat saat app baru dibuka / baru ada perubahan, lalu melambat. */
    private static final long FAST_MS = 6000L;
    private static final long SLOW_MS = 45000L;
    private static final long NIGHT_MS = 300000L;    // jam 00.00–06.00 waktu HP
    private static final long FAST_WINDOW_MS = 10 * 60000L;
    private static volatile long lastActivity = 0L;
    private static final int ID_SERVICE = 1001;

    private HandlerThread thread;
    private Handler handler;
    private volatile boolean running = false;

    /* ---------- helper statis (dipakai juga oleh MainActivity) ---------- */

    public static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel svc = new NotificationChannel(CH_SERVICE, "Withlis aktif", NotificationManager.IMPORTANCE_LOW);
            svc.setDescription("Status pemantauan wishlist kalian berdua");
            svc.setShowBadge(false);
            nm.createNotificationChannel(svc);

            NotificationChannel upd = new NotificationChannel(CH_UPDATES, "Kabar dari pasangan", NotificationManager.IMPORTANCE_HIGH);
            upd.setDescription("Wishlist, catatan, tabungan, dan tanggal baru dari pasangan");
            upd.enableVibration(true);
            upd.setVibrationPattern(new long[]{0, 140, 90, 140});
            nm.createNotificationChannel(upd);
        } catch (Exception ignored) {}
    }

    /* Dipanggil halaman (lewat watch/watchSnapshot) dan MainActivity.onResume:
       sesaat setelahnya polling kembali rapat. */
    public static void markActive() {
        lastActivity = android.os.SystemClock.elapsedRealtime();
    }

    public static boolean canNotify(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                if (ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) return false;
            }
            return NotificationManagerCompat.from(c).areNotificationsEnabled();
        } catch (Exception e) { return false; }
    }

    public static void post(Context c, int id, String title, String body, String hash) {
        post(c, id, title, body, hash, false);
    }

    /* Bulatan ungu berisi huruf depan nama pengirim. */
    private static Bitmap initial(String name) {
        Bitmap bm = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF8E5BB5);
        cv.drawCircle(64, 64, 64, p);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(64);
        p.setTextAlign(Paint.Align.CENTER);
        String s = name == null || name.isEmpty() ? "W" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase();
        cv.drawText(s, 64, 64 - (p.ascent() + p.descent()) / 2, p);
        return bm;
    }

    private static void post(Context c, int id, String title, String body, String hash, boolean chat) {
        if (!canNotify(c)) return;
        ensureChannels(c);
        try {
            Intent i = new Intent(c, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (hash != null && !hash.isEmpty()) i.putExtra("withlis_hash", hash);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(c, id, i, flags);

            NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_UPDATES)
                    .setSmallIcon(R.drawable.ic_stat_withlis)
                    .setContentTitle(title == null ? "Withlis" : title)
                    .setContentText(body == null ? "" : body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body == null ? "" : body))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                    .setContentIntent(pi)
                    .setColor(0xFF8E5BB5)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true);
            if (chat) {
                String name = title == null || title.isEmpty() ? "Pasangan" : title;
                Person sender = new Person.Builder().setName(name)
                        .setIcon(IconCompat.createWithBitmap(initial(name))).build();
                b.setStyle(new NotificationCompat.MessagingStyle(new Person.Builder().setName("Kamu").build())
                        .addMessage(body == null ? "" : body, System.currentTimeMillis(), sender))
                        .setCategory(NotificationCompat.CATEGORY_MESSAGE);
            }
            NotificationManagerCompat.from(c).notify(id, b.build());
        } catch (Exception ignored) {}
    }

    private Notification buildServiceNotification() {
        ensureChannels(this);
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, flags);
        return new NotificationCompat.Builder(this, CH_SERVICE)
                .setSmallIcon(R.drawable.ic_stat_withlis)
                .setContentTitle("Withlis aktif")
                .setContentText("Memantau wishlist kalian berdua")
                .setContentIntent(pi)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build();
    }

    /* ---------- lifecycle ---------- */

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannels(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Notification n = buildServiceNotification();
            if (Build.VERSION.SDK_INT >= 29) {
                ServiceCompat.startForeground(this, ID_SERVICE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(ID_SERVICE, n);
            }
        } catch (Exception ignored) {}

        if (!running) {
            running = true;
            thread = new HandlerThread("withlis-watch");
            thread.start();
            handler = new Handler(thread.getLooper());
            handler.post(pollTask);
        } else if (handler != null) {
            // ada sinyal baru (app dibuka / config berubah) -> segera cek
            markActive();
            handler.removeCallbacks(pollTask);
            handler.post(pollTask);
        }
        return START_STICKY;
    }

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            boolean changed = false;
            try { changed = pollOnce(); } catch (Exception ignored) {}
            if (running && handler != null) handler.postDelayed(this, nextInterval(changed));
        }
    };

    private static long nextInterval(boolean justChanged) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (justChanged) lastActivity = now;
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (hour >= 0 && hour < 6) return NIGHT_MS;
        if (now - lastActivity < FAST_WINDOW_MS) return FAST_MS;
        return SLOW_MS;
    }

    @Override
    public void onDestroy() {
        running = false;
        try { if (handler != null) handler.removeCallbacksAndMessages(null); } catch (Exception ignored) {}
        try { if (thread != null) thread.quitSafely(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /* ---------- polling + diff ---------- */

    /* true kalau ada perubahan data (dipakai untuk interval adaptif). */
    private boolean pollOnce() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String code = sp.getString("code", "");
        boolean notifyOn = sp.getBoolean("notify", true);
        if (code == null || code.isEmpty() || !sp.getBoolean("bg", true)) {
            stopSelf();
            return false;
        }

        String data = fetchRow(SUPABASE_URL, SUPABASE_KEY, code);
        if (data == null) return false; // gagal jaringan — coba lagi nanti

        JSONObject snap = snapshotOf(data);
        String prevRaw = sp.getString("snap", "");
        if (prevRaw == null || prevRaw.isEmpty()) {
            sp.edit().putString("snap", snap.toString()).apply();
            return false; // baseline pertama, jangan notifikasi
        }

        JSONObject prev;
        try { prev = new JSONObject(prevRaw); } catch (Exception e) { prev = null; }
        if (prev == null) { sp.edit().putString("snap", snap.toString()).apply(); return false; }

        int dItems = snap.optInt("items") - prev.optInt("items");
        int dNotes = snap.optInt("notes") - prev.optInt("notes");
        long dSaved = snap.optLong("saved") - prev.optLong("saved");
        int dDates = snap.optInt("dates") - prev.optInt("dates");

        if (notifyOn) {
            if (dItems > 0) {
                post(this, 2001, "Wishlist baru",
                        "Pasanganmu menambah " + dItems + " wishlist baru.", "#/home");
            }
            if (dNotes > 0) postChat(data);
            if (dSaved > 0) {
                post(this, 2003, "Tabungan bertambah",
                        "Patungan bertambah " + rupiah(dSaved) + ".", "#/patungan");
            }
            if (dDates > 0) {
                post(this, 2004, "Tanggal spesial baru",
                        "Pasanganmu menambah " + dDates + " tanggal spesial.", "#/kita");
            }
        }
        sp.edit().putString("snap", snap.toString()).apply();
        return dItems != 0 || dNotes != 0 || dSaved != 0 || dDates != 0;
    }

    /* Seperti WA: judul = nama pengirim, isi = pesan terbarunya. */
    private void postChat(String dataJson) {
        String title = "Pesan baru", body = "Ada pesan baru dari pasanganmu", hash = "#/home";
        try {
            JSONObject d = new JSONObject(dataJson);
            JSONArray it = d.optJSONArray("items");
            long newest = 0;
            for (int i = 0; it != null && i < it.length(); i++) {
                JSONObject o = it.optJSONObject(i);
                JSONArray ns = o == null ? null : o.optJSONArray("notes");
                for (int j = 0; ns != null && j < ns.length(); j++) {
                    JSONObject n = ns.optJSONObject(j);
                    if (n == null || n.optLong("ts") <= newest) continue;
                    newest = n.optLong("ts");
                    body = n.optString("text", body);
                    hash = "#/item/" + o.optString("id");
                    JSONObject members = d.optJSONObject("members");
                    JSONObject m = members == null ? null : members.optJSONObject(n.optString("uid"));
                    if (m != null) title = m.optString("name", title);
                }
            }
        } catch (Exception ignored) {}
        post(this, 2002, title, body, hash, true);
    }

    private JSONObject snapshotOf(String dataJson) {
        JSONObject out = new JSONObject();
        int items = 0, notes = 0, dates = 0;
        long saved = 0;
        try {
            JSONObject d = new JSONObject(dataJson);
            JSONArray it = d.optJSONArray("items");
            if (it != null) {
                items = it.length();
                for (int i = 0; i < it.length(); i++) {
                    JSONObject o = it.optJSONObject(i);
                    if (o == null) continue;
                    JSONArray ns = o.optJSONArray("notes");
                    if (ns != null) notes += ns.length();
                }
            }
            JSONArray gs = d.optJSONArray("goals");
            if (gs != null) {
                for (int i = 0; i < gs.length(); i++) {
                    JSONObject g = gs.optJSONObject(i);
                    if (g != null) saved += (long) g.optDouble("saved", 0);
                }
            }
            JSONArray ds = d.optJSONArray("dates");
            if (ds != null) dates = ds.length();
            out.put("items", items);
            out.put("notes", notes);
            out.put("saved", saved);
            out.put("dates", dates);
        } catch (Exception ignored) {}
        return out;
    }

    private String rupiah(long n) {
        String s = String.valueOf(Math.abs(n));
        StringBuilder b = new StringBuilder();
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (i > 0 && (len - i) % 3 == 0) b.append('.');
            b.append(s.charAt(i));
        }
        return (n < 0 ? "-" : "") + b.toString();
    }

    private String fetchRow(String baseUrl, String anonKey, String code) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(baseUrl + "/rest/v1/rpc/withlis_get").openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(9000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("apikey", anonKey);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            try (java.io.OutputStream out = conn.getOutputStream()) {
                out.write(new JSONObject().put("p_code", code).toString().getBytes("UTF-8"));
            }
            int code_ = conn.getResponseCode();
            if (code_ < 200 || code_ >= 300) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            String body = sb.toString();
            if (body.isEmpty()) return null;
            JSONArray rows = new JSONArray(body);
            if (rows.length() == 0) return null;
            JSONObject row = rows.optJSONObject(0);
            if (row == null) return null;
            JSONObject data = row.optJSONObject("data");
            if (data == null) return null;
            // pastikan baris memang milik kode pasangan ini
            JSONObject prof = data.optJSONObject("profile");
            if (prof != null) {
                String rc = prof.optString("pairingCode", "");
                if (!rc.isEmpty() && !rc.equals(code)) return null;
            }
            return data.toString();
        } catch (Exception e) {
            return null;
        } finally {
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
        }
    }
}

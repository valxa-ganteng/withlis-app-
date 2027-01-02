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
import android.location.Location;
import android.util.Base64;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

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
    public static final String CH_UPDATES = "withlis_updates2";
    static final String KEY_BALASAN = "balasan";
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
            upd.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            // saluran lama tidak bisa diubah pengaturannya, jadi diganti
            nm.deleteNotificationChannel("withlis_updates");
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
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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
                if (hash != null && hash.startsWith("#/item/")) b.addAction(aksiBalas(c, id, title, body, hash));
            }
            NotificationManagerCompat.from(c).notify(id, b.build());
        } catch (Exception ignored) {}
    }

    /* Tombol "Balas" di notifikasi pesan. */
    private static NotificationCompat.Action aksiBalas(Context c, int id, String nama, String pesan, String hash) {
        Intent i = new Intent(c, ReplyReceiver.class)
                .putExtra("id", id).putExtra("nama", nama).putExtra("pesan", pesan).putExtra("hash", hash);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(c, id, i, flags);
        return new NotificationCompat.Action.Builder(R.drawable.ic_stat_withlis, "Balas", pi)
                .addRemoteInput(new RemoteInput.Builder(KEY_BALASAN).setLabel("Tulis balasan").build())
                .setAllowGeneratedReplies(false)
                .build();
    }

    /* Ganti isi notifikasi setelah dibalas, tanpa bunyi lagi. */
    static void hasilBalas(Context c, int id, String title, String body) {
        if (!canNotify(c)) return;
        try {
            NotificationManagerCompat.from(c).notify(id, new NotificationCompat.Builder(c, CH_UPDATES)
                    .setSmallIcon(R.drawable.ic_stat_withlis)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setAutoCancel(true)
                    .setTimeoutAfter(8000)
                    .build());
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

        if (notifyOn) cekSampai(data);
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

        String nama = namaPasangan(data);
        cekWishlistBaru(sp, code, data, nama, notifyOn);
        if (notifyOn) {
            if (dNotes > 0) postChat(data);
            if (dSaved > 0) {
                post(this, 2003, "Tabungan bertambah",
                        nama + ": patungan bertambah " + rupiah(dSaved) + ".", "#/patungan");
            }
            if (dDates > 0) {
                post(this, 2004, "Tanggal spesial baru",
                        nama + " menambahkan " + dDates + " tanggal spesial.", "#/kita");
            }
        }
        sp.edit().putString("snap", snap.toString()).apply();
        return dItems != 0 || dNotes != 0 || dSaved != 0 || dDates != 0;
    }

    /* Seperti WA: judul = nama pengirim, isi = pesan terbarunya. */
    private void postChat(String dataJson) {
        String title = "Pasangan", body = "", hash = "#/home";
        try {
            JSONObject d = new JSONObject(dataJson);
            Set<String> saya = idSaya();
            JSONArray it = d.optJSONArray("items");
            long newest = 0;
            for (int i = 0; it != null && i < it.length(); i++) {
                JSONObject o = it.optJSONObject(i);
                JSONArray ns = o == null ? null : o.optJSONArray("notes");
                for (int j = 0; ns != null && j < ns.length(); j++) {
                    JSONObject n = ns.optJSONObject(j);
                    if (n == null || saya.contains(n.optString("uid")) || n.optLong("ts") <= newest) continue;
                    newest = n.optLong("ts");
                    body = n.optString("text");
                    hash = "#/item/" + o.optString("id");
                    JSONObject members = d.optJSONObject("members");
                    JSONObject m = members == null ? null : members.optJSONObject(n.optString("uid"));
                    if (m != null) title = m.optString("name", title);
                }
            }
        } catch (Exception ignored) {}
        if (!body.isEmpty()) post(this, 2002, title, body, hash, true);
    }

    /* ---------- siapa pasangan ---------- */

    private Set<String> idSaya() {
        Set<String> out = new HashSet<>();
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(sp.getString("ids", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        } catch (Exception ignored) {}
        out.add(sp.getString("id", ""));
        return out;
    }

    private String namaPasangan(String dataJson) {
        String nama = "Pasangan", terbaru = "";
        try {
            JSONObject members = new JSONObject(dataJson).optJSONObject("members");
            Set<String> saya = idSaya();
            // tanpa id HP ini, pasangan tidak bisa dibedakan
            if (members == null || saya.size() < 2 && saya.contains("")) return nama;
            for (java.util.Iterator<String> k = members.keys(); k.hasNext(); ) {
                String id = k.next();
                JSONObject m = members.optJSONObject(id);
                if (m == null || saya.contains(id) || m.optString("at").compareTo(terbaru) < 0) continue;
                terbaru = m.optString("at");
                String n = m.optString("name");
                if (!n.isEmpty() && !n.equals("Kamu")) nama = n;
            }
        } catch (Exception ignored) {}
        return nama;
    }

    /* Wishlist baru dikenali dari id yang belum pernah terlihat service ini, bukan dari
       jumlah: jumlah dari halaman bisa mendahului server sehingga share sendiri
       terbaca sebagai tambahan pasangan. */
    private void cekWishlistBaru(SharedPreferences sp, String code, String dataJson, String nama, boolean notifyOn) {
        try {
            JSONArray it = new JSONObject(dataJson).optJSONArray("items");
            if (it == null) return;
            Set<String> lama = sp.getStringSet("dilihat", null);
            boolean awal = lama == null || !code.equals(sp.getString("dilihat_kode", ""));
            Set<String> dilihat = awal ? new HashSet<String>() : new HashSet<>(lama);
            Set<String> saya = idSaya();
            int jumlah = 0;
            String judul = "";
            for (int i = 0; i < it.length(); i++) {
                JSONObject o = it.optJSONObject(i);
                if (o == null || !dilihat.add(o.optString("id"))) continue;
                if (saya.contains(o.optString("by"))) continue;
                jumlah++;
                judul = o.optString("title");
            }
            sp.edit().putStringSet("dilihat", dilihat).putString("dilihat_kode", code).apply();
            if (awal || !notifyOn || jumlah == 0) return;
            String isi = jumlah == 1
                    ? "wishlist" + (judul.isEmpty() ? "" : ": " + judul)
                    : jumlah + " wishlist";
            post(this, 2001, nama, nama + " menambahkan " + isi, "#/home");
        } catch (Exception ignored) {}
    }

    /* ---------- pasangan tiba / pergi dari tempat tersimpan ---------- */

    private static JSONObject buka(byte[] key, String enc) {
        try {
            String[] p = enc.split("\\.");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, Base64.decode(p[0], Base64.DEFAULT)));
            return new JSONObject(new String(c.doFinal(Base64.decode(p[1], Base64.DEFAULT)), "UTF-8"));
        } catch (Exception e) { return null; }
    }

    /* Kunci peta hanya ada kalau HP ini juga menyalakan bagikan lokasi. */
    private void cekSampai(String dataJson) {
        try {
            SharedPreferences lok = getSharedPreferences(LocationService.PREFS, MODE_PRIVATE);
            String k = lok.getString("key", "");
            if (k.isEmpty()) return;
            byte[] key = Base64.decode(k, Base64.DEFAULT);
            Set<String> saya = idSaya();
            saya.add(lok.getString("id", ""));

            JSONObject d = new JSONObject(dataJson);
            JSONObject locs = d.optJSONObject("locs");
            JSONArray places = d.optJSONArray("places");
            if (locs == null || places == null) return;

            String at = "", enc = "";
            for (java.util.Iterator<String> it = locs.keys(); it.hasNext(); ) {
                String id = it.next();
                JSONObject row = locs.optJSONObject(id);
                if (row == null || saya.contains(id) || row.optString("at").compareTo(at) <= 0) continue;
                at = row.optString("at");
                enc = row.optString("enc");
            }
            if (enc.isEmpty()) return;
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            if (System.currentTimeMillis() - iso.parse(at).getTime() > 15 * 60000L) return; // lokasi basi
            JSONObject dia = buka(key, enc);
            if (dia == null) return;

            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            JSONObject dulu = new JSONObject(sp.getString("di", "{}"));
            String nama = namaPasangan(dataJson);
            for (int i = 0; i < places.length(); i++) {
                JSONObject row = places.optJSONObject(i);
                JSONObject p = row == null ? null : buka(key, row.optString("enc"));
                if (p == null) continue;
                String id = row.optString("id");
                float[] jarak = new float[1];
                Location.distanceBetween(dia.getDouble("lat"), dia.getDouble("lng"), p.getDouble("lat"), p.getDouble("lng"), jarak);
                boolean ada = jarak[0] <= p.optDouble("r", 100);
                if (dulu.has(id) && dulu.optBoolean(id) != ada && p.optInt("bunyi", 1) != 0
                        && p.optInt(ada ? "tiba" : "pergi", 1) != 0) {
                    post(this, 4000 + (id.hashCode() & 0x3ff), nama,
                            nama + (ada ? " sudah sampai " : " pergi dari ") + p.optString("name", "tempat"), "#/peta");
                }
                dulu.put(id, ada);
            }
            sp.edit().putString("di", dulu.toString()).apply();
        } catch (Exception ignored) {}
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

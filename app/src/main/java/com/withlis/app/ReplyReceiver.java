package com.withlis.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import androidx.core.app.RemoteInput;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;

/* Balas pesan pasangan langsung dari notifikasi: tambah catatan lalu simpan. */
public class ReplyReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle input = RemoteInput.getResultsFromIntent(intent);
        CharSequence isi = input == null ? null : input.getCharSequence(NotifyService.KEY_BALASAN);
        if (isi == null || isi.toString().trim().isEmpty()) return;
        final String teks = isi.toString().trim();
        final Context c = context.getApplicationContext();
        final int id = intent.getIntExtra("id", 2002);
        final String nama = intent.getStringExtra("nama");
        final String hash = intent.getStringExtra("hash");
        final PendingResult hasil = goAsync();
        new Thread(() -> {
            try {
                boolean ok = false;
                try { ok = kirim(c, hash == null ? "" : hash.replace("#/item/", ""), teks); }
                catch (Exception ignored) {}
                NotifyService.hasilBalas(c, id, nama == null ? "Withlis" : nama,
                        (ok ? "Kamu: " : "Gagal terkirim, buka app: ") + teks);
            } finally {
                hasil.finish();
            }
        }).start();
    }

    private static boolean kirim(Context c, String itemId, String teks) throws Exception {
        SharedPreferences sp = c.getSharedPreferences(NotifyService.PREFS, Context.MODE_PRIVATE);
        String code = sp.getString("code", ""), uid = sp.getString("id", "");
        if (code.isEmpty() || uid.isEmpty()) return false;

        JSONArray rows = new JSONArray(rpc("withlis_get", new JSONObject().put("p_code", code)));
        if (rows.length() == 0) return false;
        JSONObject data = rows.getJSONObject(0).getJSONObject("data");
        JSONArray items = data.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (!itemId.equals(item.optString("id"))) continue;
            JSONArray notes = item.optJSONArray("notes");
            if (notes == null) item.put("notes", notes = new JSONArray());
            notes.put(new JSONObject().put("id", UUID.randomUUID().toString()).put("uid", uid)
                    .put("by", "me").put("text", teks).put("ts", System.currentTimeMillis()).put("at", ""));
            if (!"true".equals(rpc("withlis_save", new JSONObject().put("p_code", code).put("p_data", data)).trim())) return false;
            // balasan sendiri jangan dihitung sebagai pesan baru
            String snap = sp.getString("snap", "");
            if (!snap.isEmpty()) {
                JSONObject o = new JSONObject(snap);
                sp.edit().putString("snap", o.put("notes", o.optInt("notes") + 1).toString()).apply();
            }
            return true;
        }
        return false;
    }

    private static String rpc(String fn, JSONObject body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(NotifyService.SUPABASE_URL + "/rest/v1/rpc/" + fn).openConnection();
        try {
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("apikey", NotifyService.SUPABASE_KEY);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = conn.getOutputStream()) { out.write(body.toString().getBytes("UTF-8")); }
            if (conn.getResponseCode() / 100 != 2) throw new java.io.IOException("rpc " + fn);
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
}

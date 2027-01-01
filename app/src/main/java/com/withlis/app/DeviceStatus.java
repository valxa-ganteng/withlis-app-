package com.withlis.app;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.telephony.TelephonyManager;

import org.json.JSONObject;

/** Baterai, pengisian, jenis jaringan, nama WiFi, dan nama operator. */
final class DeviceStatus {
    private DeviceStatus() {}

    @SuppressWarnings("deprecation")
    static void put(Context ctx, JSONObject o) {
        Context app = ctx.getApplicationContext();
        try {
            Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                if (level >= 0 && scale > 0) o.put("batt", level * 100 / scale);
                o.put("cas", status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL ? 1 : 0);
            }
        } catch (Exception ignored) { }
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities c = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (c != null) o.put("net", c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : "Data seluler");
        } catch (Exception ignored) { }
        try {
            TelephonyManager tm = (TelephonyManager) app.getSystemService(Context.TELEPHONY_SERVICE);
            String op = tm == null ? "" : tm.getNetworkOperatorName();
            if (op != null && !op.isEmpty()) o.put("op", op);
        } catch (Exception ignored) { }
        try {
            // Android hanya memberi nama WiFi kalau izin lokasi diberikan dan GPS menyala.
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid != null && !ssid.contains("unknown ssid") && !ssid.equals("0x")) {
                o.put("wifi", ssid.replaceAll("^\"|\"$", ""));
            }
        } catch (Exception ignored) { }
    }
}

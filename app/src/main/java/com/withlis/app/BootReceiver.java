package com.withlis.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Nyalakan lagi pemantau notifikasi setelah HP restart. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            SharedPreferences sp = context.getSharedPreferences(NotifyService.PREFS, Context.MODE_PRIVATE);
            LocationService.start(context);
            String code = sp.getString("code", "");
            if (code == null || code.isEmpty() || !sp.getBoolean("bg", true)) return;
            Intent svc = new Intent(context, NotifyService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        } catch (Exception ignored) {}
    }
}

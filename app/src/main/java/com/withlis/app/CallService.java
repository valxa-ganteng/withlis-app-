package com.withlis.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

/* Menjaga mikrofon/kamera tetap boleh dipakai selama telepon berlangsung. */
public class CallService extends Service {

    private static final String CHANNEL = "withlis_telepon";
    private static final int ID = 2001;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean video = intent != null && intent.getBooleanExtra("video", false);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Sedang telepon", NotificationManager.IMPORTANCE_LOW));
        }
        int f = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent buka = PendingIntent.getActivity(this, 2001,
                new Intent(this, CallActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), f);
        PendingIntent akhiri = PendingIntent.getActivity(this, 2002,
                new Intent(this, CallActivity.class)
                        .setAction("com.withlis.app.AKHIRI")
                        .putExtra(CallActivity.EXTRA_AKHIRI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), f);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle("Sedang telepon")
                .setContentText(video ? "Video call berlangsung" : "Ketuk untuk kembali")
                .setOngoing(true)
                .setContentIntent(buka)
                .addAction(0, "Akhiri", akhiri)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                int tipe = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (video) tipe |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                startForeground(ID, n, tipe);
            } else {
                startForeground(ID, n);
            }
        } catch (Exception e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        stopSelf();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

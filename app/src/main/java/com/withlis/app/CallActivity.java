package com.withlis.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

/* MainActivity + telepon di latar belakang dan picture-in-picture.
   Status telepon dibaca dari window.__withlisCallState() milik call.js. */
public class CallActivity extends MainActivity {

    static final String EXTRA_AKHIRI = "withlis_akhiri";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webTelepon;
    private boolean terlihat = false;
    private boolean serviceNyala = false;
    private boolean videoAktif = false;
    private boolean kameraService = false;
    private boolean berdering = false;
    static final String EXTRA_JAWAB = "withlis_jawab";
    private static final int ID_MASUK = 2003;

    private final Runnable cek = new Runnable() {
        @Override public void run() {
            if (webTelepon != null) {
                webTelepon.evaluateJavascript(
                        "window.__withlisCallState?window.__withlisCallState():null",
                        CallActivity.this::terapkan);
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webTelepon = cariWebView(findViewById(android.R.id.content));
        handler.post(cek);
        akhiriBilaDiminta(getIntent());
    }

    private static WebView cariWebView(View v) {
        if (v instanceof WebView) return (WebView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                WebView w = cariWebView(g.getChildAt(i));
                if (w != null) return w;
            }
        }
        return null;
    }

    private boolean diizinkan(String izin) {
        return ContextCompat.checkSelfPermission(this, izin) == PackageManager.PERMISSION_GRANTED;
    }

    private void terapkan(String json) {
        boolean aktif = false;
        boolean masuk = false;
        boolean video = false;
        boolean kamera = false;
        try {
            if (json != null && !"null".equals(json)) {
                JSONObject o = new JSONObject(json);
                masuk = "incoming".equals(o.optString("state"));
                aktif = !masuk;
                video = aktif && o.optBoolean("video");
                kamera = aktif && o.optBoolean("cam") && diizinkan(Manifest.permission.CAMERA);
            }
        } catch (Exception ignored) {}

        if (masuk && !terlihat && !berdering) { tampilkanMasuk(); berdering = true; }
        else if (berdering && (!masuk || terlihat)) { tutupMasuk(); }

        if (aktif && (!serviceNyala || (kamera && !kameraService)) && terlihat
                && diizinkan(Manifest.permission.RECORD_AUDIO)) {
            try {
                ContextCompat.startForegroundService(this,
                        new Intent(this, CallService.class).putExtra("video", kamera));
                serviceNyala = true;
                kameraService = kamera;
            } catch (Exception ignored) {}
        } else if (!aktif && serviceNyala) {
            stopService(new Intent(this, CallService.class));
            serviceNyala = false;
            kameraService = false;
        }

        if (video != videoAktif) {
            videoAktif = video;
            if (Build.VERSION.SDK_INT >= 31) {
                try { setPictureInPictureParams(paramsPip()); } catch (Exception ignored) {}
            }
            if (!video && Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode()) {
                moveTaskToBack(false);
            }
        }
    }

    private PendingIntent niat(int kode, String extra) {
        Intent i = new Intent(this, CallActivity.class)
                .setAction("com.withlis.app.MASUK" + kode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (extra != null) i.putExtra(extra, true);
        return PendingIntent.getActivity(this, kode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void tampilkanMasuk() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(
                    "withlis_masuk", "Telepon masuk", NotificationManager.IMPORTANCE_HIGH);
            c.setSound(null, null); // dering sudah dibunyikan call.js
            nm.createNotificationChannel(c);
        }
        try {
            nm.notify(ID_MASUK, new NotificationCompat.Builder(this, "withlis_masuk")
                    .setSmallIcon(android.R.drawable.sym_action_call)
                    .setContentTitle("Telepon masuk")
                    .setContentText("Withlis")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setOngoing(true)
                    .setTimeoutAfter(46000)
                    .setContentIntent(niat(2004, null))
                    .addAction(0, "Tolak", niat(2005, EXTRA_AKHIRI))
                    .addAction(0, "Jawab", niat(2006, EXTRA_JAWAB))
                    .build());
        } catch (SecurityException ignored) {}
    }

    private void tutupMasuk() {
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(ID_MASUK);
        berdering = false;
    }

    @androidx.annotation.RequiresApi(26)
    private PictureInPictureParams paramsPip() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(9, 16));
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(videoAktif);
            // isi jendela bukan pemutar video murni: tanpa ini geser/ubah ukuran patah-patah
            b.setSeamlessResizeEnabled(false);
        }
        return b.build();
    }

    /* Android 8-11: masuk PiP saat tombol Home ditekan. Android 12+ otomatis. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (videoAktif && Build.VERSION.SDK_INT >= 26 && Build.VERSION.SDK_INT < 31) {
            try { enterPictureInPictureMode(paramsPip()); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean pip, Configuration config) {
        super.onPictureInPictureModeChanged(pip, config);
        if (webTelepon == null) return;
        String js = "(function(p){window.__withlisPip&&window.__withlisPip(p);var n=document.getElementById('wl-call-name');"
                + "if(n)n.parentNode.id='wl-call-head';"
                + "var s=document.getElementById('wl-pip');"
                + "if(!s){s=document.createElement('style');s.id='wl-pip';document.head.appendChild(s);}"
                + "s.textContent=p?'#wl-call-head,#wl-call-controls,#wl-call-local{display:none!important}"
                + "#wl-call-avatar{transform:translate(-50%,-50%) scale(.5)!important;top:50%!important}':'';})("
                + pip + ")";
        webTelepon.evaluateJavascript(js, null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        terlihat = true;
    }

    @Override
    protected void onStop() {
        terlihat = false;
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        akhiriBilaDiminta(intent);
    }

    private void akhiriBilaDiminta(Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_JAWAB, false)) {
            intent.removeExtra(EXTRA_JAWAB);
            tutupMasuk();
            if (webTelepon != null) {
                webTelepon.evaluateJavascript("window.__withlisAnswer&&window.__withlisAnswer()", null);
            }
        }
        if (intent == null || !intent.getBooleanExtra(EXTRA_AKHIRI, false)) return;
        intent.removeExtra(EXTRA_AKHIRI);
        if (webTelepon != null) {
            webTelepon.evaluateJavascript("window.__withlisEndCall&&window.__withlisEndCall()", null);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(cek);
        tutupMasuk();
        stopService(new Intent(this, CallService.class));
        webTelepon = null;
        super.onDestroy();
    }
}

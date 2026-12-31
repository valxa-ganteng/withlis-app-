package com.withlis.app;

import android.content.Context;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

/**
 * Suara panggilan native untuk WebView/WebRTC.
 * Ringtone incoming dan ringback outgoing dihentikan bersamaan dengan state panggilan.
 */
final class CallAudio {
    private final Context context;
    private final AudioManager audioManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Ringtone ringtone;
    private ToneGenerator toneGenerator;
    private boolean active = false;
    private boolean outgoing = false;

    private final Runnable ringback = new Runnable() {
        @Override
        public void run() {
            if (!active || !outgoing || toneGenerator == null) return;
            try {
                toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 900);
                handler.postDelayed(this, 2200);
            } catch (Exception ignored) {}
        }
    };

    CallAudio(Context context) {
        this.context = context.getApplicationContext();
        audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
    }

    void startIncoming() {
        stopSound();
        outgoing = false;
        active = true;
        try {
            if (audioManager != null) audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            ringtone = RingtoneManager.getRingtone(context, uri);
            if (ringtone != null) {
                ringtone.setStreamType(AudioManager.STREAM_RING);
                ringtone.play();
                return;
            }
        } catch (Exception ignored) {}
        // Fallback jika ringtone sistem tidak tersedia.
        startOutgoingTone(false);
    }

    void startOutgoing() {
        stopSound();
        outgoing = true;
        active = true;
        try {
            if (audioManager != null) audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            startOutgoingTone(true);
        } catch (Exception ignored) {}
    }

    private void startOutgoingTone(boolean repeat) {
        try {
            toneGenerator = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75);
            if (repeat) handler.post(ringback);
            else toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 500);
        } catch (Exception ignored) {}
    }

    void stopSound() {
        active = false;
        outgoing = false;
        handler.removeCallbacks(ringback);
        if (ringtone != null) {
            try { ringtone.stop(); } catch (Exception ignored) {}
            ringtone = null;
        }
        if (toneGenerator != null) {
            try { toneGenerator.release(); } catch (Exception ignored) {}
            toneGenerator = null;
        }
    }

    void setSpeaker(boolean on) {
        try {
            if (audioManager != null) {
                audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                audioManager.setSpeakerphoneOn(on);
            }
        } catch (Exception ignored) {}
    }

    void endCall() {
        stopSound();
        try {
            if (audioManager != null) {
                audioManager.setSpeakerphoneOn(false);
                audioManager.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Exception ignored) {}
    }

    void release() {
        endCall();
    }
}

package com.withlis.app;

import android.content.Context;
import android.media.AudioManager;

/** Mengatur audio route WebRTC; nada panggilan dibuat oleh kode Web Audio di call.js. */
final class CallAudio {
    private final AudioManager audioManager;

    CallAudio(Context context) {
        audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    void beginCall() {
        try {
            if (audioManager != null) audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        } catch (Exception ignored) {}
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

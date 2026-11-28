package com.example.oneuidialer;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/** غلاف بسيط حول TextToSpeech بصوت عالٍ (يتبع مستوى صوت الرنين) */
final class Speaker {

    private TextToSpeech tts;
    private boolean ready = false;

    Speaker(Context ctx) {
        try {
            tts = new TextToSpeech(ctx.getApplicationContext(), new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    if (status != TextToSpeech.SUCCESS || tts == null) return;
                    try {
                        tts.setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build());
                    } catch (Exception ignored) {
                    }
                    int r = tts.setLanguage(new Locale("ar"));
                    ready = (r != TextToSpeech.LANG_MISSING_DATA
                            && r != TextToSpeech.LANG_NOT_SUPPORTED);
                    if (!ready) {
                        int r2 = tts.setLanguage(Locale.getDefault());
                        ready = (r2 != TextToSpeech.LANG_MISSING_DATA
                                && r2 != TextToSpeech.LANG_NOT_SUPPORTED);
                    }
                }
            });
        } catch (Exception e) {
            tts = null;
            ready = false;
        }
    }

    boolean isReady() {
        return ready && tts != null;
    }

    void speak(String text) {
        if (!isReady()) return;
        try {
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "oneui_speak");
        } catch (Exception ignored) {
        }
    }

    void stop() {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {
        }
    }

    void shutdown() {
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) {
        }
        tts = null;
        ready = false;
    }
}

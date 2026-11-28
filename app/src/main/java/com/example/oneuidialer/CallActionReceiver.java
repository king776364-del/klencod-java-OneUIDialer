package com.example.oneuidialer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telecom.Call;
import android.telecom.VideoProfile;

/** أزرار الإشعار: رد / رفض / إنهاء */
public class CallActionReceiver extends BroadcastReceiver {

    static final String ACTION_ANSWER = "com.example.oneuidialer.ANSWER";
    static final String ACTION_DECLINE = "com.example.oneuidialer.DECLINE";
    static final String ACTION_END = "com.example.oneuidialer.END";

    @Override
    public void onReceive(Context context, Intent intent) {
        Call call = CallManager.current();
        if (call == null || intent == null || intent.getAction() == null) return;
        String a = intent.getAction();
        try {
            if (ACTION_ANSWER.equals(a)) {
                call.answer(VideoProfile.STATE_AUDIO_ONLY);
                Intent ui = new Intent(context, InCallActivity.class);
                ui.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(ui);
            } else if (ACTION_DECLINE.equals(a)) {
                call.reject(false, null);
            } else if (ACTION_END.equals(a)) {
                call.disconnect();
            }
        } catch (Exception ignored) {
        }
    }
}

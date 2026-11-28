package com.example.oneuidialer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

/**
 * قلب التطبيق عندما يكون هو الاتصال الافتراضي: يستقبل كل المكالمات،
 * يعرض شاشة الفيديو، ينطق اسم المتصل، يطفئ الشاشة قرب الأذن، ويبدأ التسجيل.
 */
public class InCallServiceImpl extends InCallService {

    private static final String CH_INCOMING = "incoming_calls";
    private static final String CH_ONGOING = "ongoing_calls";
    private static final int NOTIF_ID = 4242;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Speaker speaker;
    private PowerManager.WakeLock proxLock;

    private Call announcedCall;
    private String announceText = "";
    private int announceCount = 0;

    private final Call.Callback callCallback = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
            onAnyChange();
        }

        @Override
        public void onDetailsChanged(Call call, Call.Details details) {
            CallManager.notifyChanged();
        }
    };

    private final Runnable announceRunnable = new Runnable() {
        @Override
        public void run() {
            if (announcedCall == null) return;
            if (speaker == null || !speaker.isReady()) {
                if (announceCount < 20) {
                    announceCount++;
                    handler.postDelayed(this, 600);
                }
                return;
            }
            speaker.speak(announceText);
            announceCount += 5;
            if (announceCount < 60) handler.postDelayed(this, 6000);
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(Util.PREFS, MODE_PRIVATE);
        CallManager.service = this;
        createChannels();
    }

    @Override
    public void onDestroy() {
        stopAnnounce();
        releaseProx();
        CallRecorder.stop();
        if (speaker != null) speaker.shutdown();
        speaker = null;
        if (CallManager.service == this) CallManager.service = null;
        super.onDestroy();
    }

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        CallManager.service = this;
        call.registerCallback(callCallback);
        CallManager.add(this, call);
        onAnyChange();
        launchUi();
    }

    @Override
    public void onCallRemoved(Call call) {
        super.onCallRemoved(call);
        try {
            call.unregisterCallback(callCallback);
        } catch (Exception ignored) {
        }
        CallManager.remove(call);
        if (CallManager.calls.isEmpty()) {
            stopAnnounce();
            releaseProx();
            CallRecorder.stop();
            cancelNotification();
        } else {
            onAnyChange();
        }
    }

    @Override
    public void onCallAudioStateChanged(CallAudioState audioState) {
        super.onCallAudioStateChanged(audioState);
        updateProximity();
        CallManager.notifyChanged();
    }

    // ------------------------------------------------------------------ coordination

    @SuppressWarnings("deprecation")
    private void onAnyChange() {
        CallManager.notifyChanged();
        updateNotification();
        updateAnnounce();
        updateProximity();

        Call c = CallManager.current();
        if (c != null && c.getState() == Call.STATE_ACTIVE
                && prefs.getBoolean(Util.KEY_AUTO_REC, false)
                && !CallRecorder.isRecording()
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            CallRecorder.start(getApplicationContext(), CallManager.numberOf(c));
        }
    }

    private void launchUi() {
        try {
            Intent i = new Intent(this, InCallActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ notifications

    private void createChannels() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel in = new NotificationChannel(CH_INCOMING,
                    getString(R.string.notif_incoming_channel), NotificationManager.IMPORTANCE_HIGH);
            in.setSound(null, null);
            NotificationChannel on = new NotificationChannel(CH_ONGOING,
                    getString(R.string.notif_ongoing_channel), NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(in);
            nm.createNotificationChannel(on);
        } catch (Exception ignored) {
        }
    }

    private PendingIntent actionIntent(String action, int req) {
        Intent i = new Intent(this, CallActionReceiver.class);
        i.setAction(action);
        return PendingIntent.getBroadcast(this, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @SuppressWarnings("deprecation")
    private void updateNotification() {
        Call c = CallManager.current();
        if (c == null) {
            cancelNotification();
            return;
        }
        try {
            boolean ringing = c.getState() == Call.STATE_RINGING;
            String number = CallManager.numberOf(c);
            String name = CallManager.nameOf(c);
            String title = name.length() > 0 ? name
                    : (number.length() > 0 ? number : getString(R.string.call_unknown_number));

            Intent open = new Intent(this, InCallActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = new Notification.Builder(this, ringing ? CH_INCOMING : CH_ONGOING);
            b.setSmallIcon(R.drawable.ic_call);
            b.setContentTitle(title);
            b.setContentText(getString(ringing ? R.string.call_incoming : R.string.notif_ongoing_text));
            b.setCategory(Notification.CATEGORY_CALL);
            b.setOngoing(true);
            b.setContentIntent(openPi);

            if (ringing) {
                b.setFullScreenIntent(openPi, true);
                b.addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_call_end),
                        getString(R.string.notif_decline),
                        actionIntent(CallActionReceiver.ACTION_DECLINE, 2)).build());
                b.addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_call),
                        getString(R.string.notif_answer),
                        actionIntent(CallActionReceiver.ACTION_ANSWER, 3)).build());
            } else {
                b.addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_call_end),
                        getString(R.string.notif_end),
                        actionIntent(CallActionReceiver.ACTION_END, 4)).build());
            }

            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, b.build());
        } catch (Exception ignored) {
        }
    }

    private void cancelNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.cancel(NOTIF_ID);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ announce caller name

    @SuppressWarnings("deprecation")
    private void updateAnnounce() {
        Call c = CallManager.current();
        boolean ringing = c != null && c.getState() == Call.STATE_RINGING;
        if (ringing && prefs.getBoolean(Util.KEY_ANNOUNCE, true)) {
            if (announcedCall != c) {
                announcedCall = c;
                announceCount = 0;
                announceText = buildSpeech(c);
                if (speaker == null) speaker = new Speaker(this);
                handler.removeCallbacks(announceRunnable);
                handler.postDelayed(announceRunnable, 700);
            }
        } else {
            stopAnnounce();
        }
    }

    private String buildSpeech(Call c) {
        String name = CallManager.nameOf(c);
        String number = CallManager.numberOf(c);
        if (name.length() > 0) return getString(R.string.speech_incoming_named, name);
        if (number.length() > 0) {
            return getString(R.string.speech_incoming_number, Util.spokenNumber(number));
        }
        return getString(R.string.speech_incoming_unknown);
    }

    private void stopAnnounce() {
        announcedCall = null;
        handler.removeCallbacks(announceRunnable);
        if (speaker != null) speaker.stop();
    }

    // ------------------------------------------------------------------ proximity sensor

    @SuppressWarnings("deprecation")
    private void updateProximity() {
        boolean want = false;
        if (prefs.getBoolean(Util.KEY_PROX, true)) {
            Call c = CallManager.current();
            if (c != null) {
                int s = c.getState();
                if (s == Call.STATE_ACTIVE || s == Call.STATE_DIALING || s == Call.STATE_CONNECTING) {
                    CallAudioState as = getCallAudioState();
                    want = as != null && as.getRoute() == CallAudioState.ROUTE_EARPIECE;
                }
            }
        }
        if (want) acquireProx();
        else releaseProx();
    }

    private void acquireProx() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null || !pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return;
            if (proxLock == null) {
                proxLock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "oneuidialer:prox");
                proxLock.setReferenceCounted(false);
            }
            if (!proxLock.isHeld()) proxLock.acquire(4 * 60 * 60 * 1000L);
        } catch (Exception ignored) {
        }
    }

    private void releaseProx() {
        try {
            if (proxLock != null && proxLock.isHeld()) {
                proxLock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY);
            }
        } catch (Exception ignored) {
        }
    }
}

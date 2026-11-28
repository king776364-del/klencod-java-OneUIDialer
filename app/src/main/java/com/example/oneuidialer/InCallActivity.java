package com.example.oneuidialer;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.VideoProfile;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

/** شاشة المكالمة: فيديو خلفية + اسم المتصل + أزرار الرد والكتم والسماعة والتسجيل */
public class InCallActivity extends Activity
        implements View.OnClickListener, CallManager.Listener {

    private static final int REQ_RECORD = 301;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private VideoView callVideo;
    private TextView txtCallState, callName, callNumber, callAvatarText, txtDtmf;
    private ImageView callAvatarIcon;
    private View callAvatarBox, panelActive, panelRinging, dtmfPad;
    private boolean finishing = false;

    private final StringBuilder dtmf = new StringBuilder();

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(Util.PREFS, MODE_PRIVATE);

        // إظهار الشاشة فوق القفل وإضاءتها عند المكالمة الواردة
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }

        setContentView(R.layout.activity_incall);
        bindViews();
        buildDtmfPad();
        CallManager.addListener(this);
        refresh();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startVideo();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        try {
            if (callVideo.isPlaying()) callVideo.pause();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        CallManager.removeListener(this);
        handler.removeCallbacksAndMessages(null);
        try {
            callVideo.stopPlayback();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (dtmfPad.getVisibility() == View.VISIBLE) {
            dtmfPad.setVisibility(View.GONE);
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    public void onCallsChanged() {
        refresh();
    }

    // ------------------------------------------------------------------ views

    private void bindViews() {
        callVideo = (VideoView) findViewById(R.id.callVideo);
        txtCallState = (TextView) findViewById(R.id.txtCallState);
        callName = (TextView) findViewById(R.id.callName);
        callNumber = (TextView) findViewById(R.id.callNumber);
        callAvatarText = (TextView) findViewById(R.id.callAvatarText);
        callAvatarIcon = (ImageView) findViewById(R.id.callAvatarIcon);
        callAvatarBox = findViewById(R.id.callAvatarBox);
        panelActive = findViewById(R.id.panelActive);
        panelRinging = findViewById(R.id.panelRinging);
        dtmfPad = findViewById(R.id.dtmfPad);
        txtDtmf = (TextView) findViewById(R.id.txtDtmf);

        int[] ids = {R.id.btnMute, R.id.btnSpeaker, R.id.btnKeypad, R.id.btnRecord,
                R.id.btnEnd, R.id.btnAnswer, R.id.btnDecline, R.id.btnDtmfHide};
        for (int i = 0; i < ids.length; i++) findViewById(ids[i]).setOnClickListener(this);
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        Call call = CallManager.current();
        InCallServiceImpl svc = CallManager.service;
        try {
            if (id == R.id.btnAnswer && call != null) {
                call.answer(VideoProfile.STATE_AUDIO_ONLY);
            } else if (id == R.id.btnDecline && call != null) {
                call.reject(false, null);
            } else if (id == R.id.btnEnd && call != null) {
                call.disconnect();
            } else if (id == R.id.btnMute && svc != null) {
                CallAudioState as = svc.getCallAudioState();
                svc.setMuted(!(as != null && as.isMuted()));
            } else if (id == R.id.btnSpeaker && svc != null) {
                CallAudioState as = svc.getCallAudioState();
                boolean speaker = as != null && as.getRoute() == CallAudioState.ROUTE_SPEAKER;
                svc.setAudioRoute(speaker ? CallAudioState.ROUTE_WIRED_OR_EARPIECE
                        : CallAudioState.ROUTE_SPEAKER);
            } else if (id == R.id.btnKeypad) {
                dtmf.setLength(0);
                txtDtmf.setText("");
                dtmfPad.setVisibility(View.VISIBLE);
            } else if (id == R.id.btnDtmfHide) {
                dtmfPad.setVisibility(View.GONE);
            } else if (id == R.id.btnRecord) {
                toggleRecording(call);
            }
        } catch (Exception ignored) {
        }
        refresh();
    }

    private void toggleRecording(Call call) {
        if (CallRecorder.isRecording()) {
            CallRecorder.stop();
            Toast.makeText(this, R.string.rec_saved, Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_RECORD);
            Toast.makeText(this, R.string.rec_need_permission, Toast.LENGTH_SHORT).show();
            return;
        }
        String number = call == null ? "" : CallManager.numberOf(call);
        if (CallRecorder.start(getApplicationContext(), number) != null) {
            Toast.makeText(this, R.string.rec_started_hint, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, R.string.rec_failed, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ state

    @SuppressWarnings("deprecation")
    private void refresh() {
        Call call = CallManager.current();
        if (call == null) {
            if (!finishing) {
                finishing = true;
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (CallManager.current() == null) finish();
                        else finishing = false;
                    }
                }, 700);
            }
            return;
        }
        finishing = false;

        String number = CallManager.numberOf(call);
        String name = CallManager.nameOf(call);
        boolean hasName = name.length() > 0;
        String title = hasName ? name
                : (number.length() > 0 ? number : getString(R.string.call_unknown_number));
        callName.setText(title);
        callNumber.setText(hasName ? number : "");

        if (hasName) {
            callAvatarText.setText(name.substring(0, 1).toUpperCase());
            callAvatarIcon.setVisibility(View.GONE);
        } else {
            callAvatarText.setText("");
            callAvatarIcon.setVisibility(View.VISIBLE);
        }
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(Util.colorForName(name));
        callAvatarBox.setBackground(gd);

        int state = call.getState();
        boolean ringing = state == Call.STATE_RINGING;
        panelRinging.setVisibility(ringing ? View.VISIBLE : View.GONE);
        panelActive.setVisibility(ringing ? View.GONE : View.VISIBLE);

        if (ringing) {
            txtCallState.setText(R.string.call_incoming);
        } else if (state == Call.STATE_ACTIVE) {
            txtCallState.setText(elapsed(call));
        } else if (state == Call.STATE_HOLDING) {
            txtCallState.setText(R.string.call_holding);
        } else if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
            txtCallState.setText(R.string.call_ended);
        } else {
            txtCallState.setText(R.string.call_dialing);
        }

        InCallServiceImpl svc = CallManager.service;
        CallAudioState as = svc == null ? null : svc.getCallAudioState();
        setToggle(R.id.btnMuteIcon, as != null && as.isMuted());
        setToggle(R.id.btnSpeakerIcon, as != null && as.getRoute() == CallAudioState.ROUTE_SPEAKER);
        boolean rec = CallRecorder.isRecording();
        setToggle(R.id.btnRecordIcon, rec);
        ((TextView) findViewById(R.id.btnRecordLabel))
                .setText(rec ? R.string.act_recording : R.string.act_record);
    }

    private String elapsed(Call call) {
        long start = 0;
        try {
            start = call.getDetails().getConnectTimeMillis();
        } catch (Exception ignored) {
        }
        long sec = start <= 0 ? 0 : Math.max(0, (System.currentTimeMillis() - start) / 1000);
        long m = sec / 60;
        long s = sec % 60;
        return (m < 10 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s;
    }

    private void setToggle(int iconId, boolean active) {
        ImageView iv = (ImageView) findViewById(iconId);
        iv.setBackgroundResource(active ? R.drawable.circle_white : R.drawable.circle_dark);
        iv.setColorFilter(active ? 0xFF1A211E : 0xFFFFFFFF);
    }

    // ------------------------------------------------------------------ video background

    private void startVideo() {
        String saved = prefs.getString(Util.KEY_VIDEO, null);
        if (saved == null) {
            callVideo.setVisibility(View.GONE);
            return;
        }
        try {
            callVideo.setVisibility(View.VISIBLE);
            callVideo.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    try {
                        mp.setLooping(true);
                        mp.setVolume(0f, 0f);
                        mp.start();
                    } catch (Exception ignored) {
                    }
                }
            });
            callVideo.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    callVideo.setVisibility(View.GONE);
                    return true;
                }
            });
            callVideo.setVideoURI(Uri.parse(saved));
        } catch (Exception e) {
            callVideo.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------ DTMF keypad

    private void buildDtmfPad() {
        LinearLayout grid = (LinearLayout) findViewById(R.id.dtmfGrid);
        String[][] rows = {
                {"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}
        };
        View.OnTouchListener touch = new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                Object tag = v.getTag();
                Call call = CallManager.current();
                if (tag == null || call == null) return false;
                char ch = tag.toString().charAt(0);
                try {
                    if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                        v.setPressed(true);
                        call.playDtmfTone(ch);
                        if (dtmf.length() < 30) dtmf.append(ch);
                        txtDtmf.setText(dtmf.toString());
                    } else if (ev.getAction() == MotionEvent.ACTION_UP
                            || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                        v.setPressed(false);
                        call.stopDtmfTone();
                    }
                } catch (Exception ignored) {
                }
                return true;
            }
        };
        float density = getResources().getDisplayMetrics().density;
        int m = (int) (5 * density + 0.5f);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            grid.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            for (int c = 0; c < rows[r].length; c++) {
                TextView key = new TextView(this);
                key.setText(rows[r][c]);
                key.setTag(rows[r][c]);
                key.setTextSize(30);
                key.setTextColor(0xFFFFFFFF);
                key.setGravity(Gravity.CENTER);
                key.setBackgroundResource(R.drawable.key_pill);
                key.setOnTouchListener(touch);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins(m, m, m, m);
                row.addView(key, lp);
            }
        }
    }
}

package com.example.oneuidialer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity implements View.OnClickListener {

    private static final int REQ_PERMS = 100;
    private static final int REQ_VIDEO = 101;
    private static final int REQ_ROLE = 102;
    private static final int REQ_CALL = 103;
    private static final int REQ_WRITE_LOG = 104;

    private static final int PAGE_HOME = 0;
    private static final int PAGE_KEYPAD = 1;
    private static final int PAGE_CONTACTS = 2;
    private static final int PAGE_SETTINGS = 3;

    private static final int TYPE_CONTACT = 0;
    private static final int TYPE_IN = 1;
    private static final int TYPE_OUT = 2;
    private static final int TYPE_MISSED = 3;

    private static final int SHAPE_SINGLE = 0;
    private static final int SHAPE_TOP = 1;
    private static final int SHAPE_MID = 2;
    private static final int SHAPE_BOTTOM = 3;

    /** جهة اتصال أو مكالمة حديثة */
    static class Entry {
        String name = "";
        String number = "";
        String digits = "";
        String label = "";
        String place = "";
        boolean starred;
        int type = TYPE_CONTACT;
        long date;
    }

    /** صف في القائمة: عنوان قسم أو سجل */
    static class Row {
        String header;
        Entry entry;
        int shape = SHAPE_SINGLE;
    }

    private final List<Entry> allContacts = new ArrayList<Entry>();
    private final List<Entry> recents = new ArrayList<Entry>();
    private final List<Row> homeRows = new ArrayList<Row>();
    private final List<Row> contactRows = new ArrayList<Row>();
    private RowAdapter homeAdapter, contactAdapter;

    private final View[] pages = new View[4];
    private int currentPage = PAGE_HOME;

    private String homeQuery = "";
    private String contactQuery = "";
    private final StringBuilder dial = new StringBuilder();

    private TextView txtDial, txtEmptyHome, txtEmptyContacts, txtVideoName, txtDefaultStatus;
    private TextView txtSuggestLabel;
    private View drawerOverlay, bottomNav, btnBackspace, navHomePill, navKeypadPill;
    private LinearLayout suggestList;
    private VideoView videoPreview;
    private Switch switchAnnounce, switchAutoRecord, switchProximity;

    private SharedPreferences prefs;
    private Speaker speaker;
    private ToneGenerator toneGen;
    private String pendingNumber;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(Util.PREFS, MODE_PRIVATE);

        speaker = new Speaker(this);
        bindViews();
        buildKeypad();
        setupLists();
        loadPreview();

        showPage(PAGE_HOME);
        requestBasicPermissions();
        loadContacts();

        if (savedInstanceState == null) handleDialIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDialIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadRecents();
        updateDefaultStatus();
        try {
            if (currentPage == PAGE_SETTINGS && videoPreview.getVisibility() == View.VISIBLE) {
                videoPreview.start();
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            if (videoPreview != null && videoPreview.isPlaying()) videoPreview.pause();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        if (speaker != null) speaker.shutdown();
        try {
            if (toneGen != null) toneGen.release();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (drawerOverlay.getVisibility() == View.VISIBLE) {
            closeDrawer();
        } else if (currentPage != PAGE_HOME) {
            showPage(PAGE_HOME);
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ views

    private void bindViews() {
        txtDial = (TextView) findViewById(R.id.txtDial);
        txtEmptyHome = (TextView) findViewById(R.id.txtEmptyHome);
        txtEmptyContacts = (TextView) findViewById(R.id.txtEmptyContacts);
        txtVideoName = (TextView) findViewById(R.id.txtVideoName);
        txtDefaultStatus = (TextView) findViewById(R.id.txtDefaultStatus);
        txtSuggestLabel = (TextView) findViewById(R.id.txtSuggestLabel);
        drawerOverlay = findViewById(R.id.drawerOverlay);
        bottomNav = findViewById(R.id.bottomNav);
        btnBackspace = findViewById(R.id.btnBackspace);
        navHomePill = findViewById(R.id.navHomePill);
        navKeypadPill = findViewById(R.id.navKeypadPill);
        suggestList = (LinearLayout) findViewById(R.id.suggestList);
        videoPreview = (VideoView) findViewById(R.id.videoPreview);
        switchAnnounce = (Switch) findViewById(R.id.switchAnnounce);
        switchAutoRecord = (Switch) findViewById(R.id.switchAutoRecord);
        switchProximity = (Switch) findViewById(R.id.switchProximity);

        pages[PAGE_HOME] = findViewById(R.id.pageHome);
        pages[PAGE_KEYPAD] = findViewById(R.id.pageKeypad);
        pages[PAGE_CONTACTS] = findViewById(R.id.pageContacts);
        pages[PAGE_SETTINGS] = findViewById(R.id.pageSettings);

        int[] clickable = {
                R.id.btnMenu, R.id.drawerOverlay, R.id.drawerContacts, R.id.drawerRecordings,
                R.id.drawerSettings, R.id.drawerClearLog, R.id.navHome, R.id.navKeypad,
                R.id.btnCall, R.id.btnBackspace, R.id.btnBackContacts, R.id.btnBackSettings,
                R.id.btnDefaultDialer, R.id.btnPickVideo, R.id.btnClearVideo,
                R.id.btnTestTts, R.id.btnOpenRecordings
        };
        for (int i = 0; i < clickable.length; i++) {
            findViewById(clickable[i]).setOnClickListener(this);
        }

        btnBackspace.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                dial.setLength(0);
                updateDialDisplay();
                return true;
            }
        });

        ((EditText) findViewById(R.id.edtSearchHome)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                homeQuery = s == null ? "" : s.toString().trim();
                rebuildHome();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        ((EditText) findViewById(R.id.edtSearchContacts)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                contactQuery = s == null ? "" : s.toString().trim();
                rebuildContacts();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        bindSwitch(switchAnnounce, Util.KEY_ANNOUNCE, true);
        bindSwitch(switchAutoRecord, Util.KEY_AUTO_REC, false);
        bindSwitch(switchProximity, Util.KEY_PROX, true);
    }

    private void bindSwitch(Switch sw, final String key, boolean def) {
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
            }
        });
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.btnMenu) {
            openDrawer();
        } else if (id == R.id.drawerOverlay) {
            closeDrawer();
        } else if (id == R.id.drawerContacts) {
            closeDrawer();
            showPage(PAGE_CONTACTS);
        } else if (id == R.id.drawerRecordings || id == R.id.btnOpenRecordings) {
            closeDrawer();
            startActivity(new Intent(this, RecordingsActivity.class));
        } else if (id == R.id.drawerSettings) {
            closeDrawer();
            showPage(PAGE_SETTINGS);
        } else if (id == R.id.drawerClearLog) {
            closeDrawer();
            confirmClearLog();
        } else if (id == R.id.navHome) {
            showPage(PAGE_HOME);
        } else if (id == R.id.navKeypad) {
            showPage(PAGE_KEYPAD);
        } else if (id == R.id.btnBackContacts || id == R.id.btnBackSettings) {
            showPage(PAGE_HOME);
        } else if (id == R.id.btnCall) {
            if (dial.length() == 0) {
                Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            } else {
                placeCall(dial.toString());
            }
        } else if (id == R.id.btnBackspace) {
            if (dial.length() > 0) {
                dial.deleteCharAt(dial.length() - 1);
                updateDialDisplay();
            }
        } else if (id == R.id.btnDefaultDialer) {
            requestDefaultDialer();
        } else if (id == R.id.btnPickVideo) {
            pickVideo();
        } else if (id == R.id.btnClearVideo) {
            prefs.edit().remove(Util.KEY_VIDEO).apply();
            try {
                videoPreview.stopPlayback();
            } catch (Exception ignored) {
            }
            loadPreview();
        } else if (id == R.id.btnTestTts) {
            testSpeech();
        }
    }

    private void showPage(int index) {
        currentPage = index;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        boolean mainTabs = index == PAGE_HOME || index == PAGE_KEYPAD;
        bottomNav.setVisibility(mainTabs ? View.VISIBLE : View.GONE);
        navHomePill.setBackgroundResource(index == PAGE_HOME ? R.drawable.nav_pill_active : 0);
        navKeypadPill.setBackgroundResource(index == PAGE_KEYPAD ? R.drawable.nav_pill_active : 0);

        hideKeyboard();
        if (index == PAGE_KEYPAD) refreshSuggestions();
        if (index == PAGE_SETTINGS) {
            updateDefaultStatus();
            try {
                if (videoPreview.getVisibility() == View.VISIBLE) videoPreview.start();
            } catch (Exception ignored) {
            }
        }
    }

    private void openDrawer() {
        hideKeyboard();
        drawerOverlay.setVisibility(View.VISIBLE);
    }

    private void closeDrawer() {
        drawerOverlay.setVisibility(View.GONE);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------------ keypad

    private CharSequence keyLabel(String digit, String sub) {
        SpannableStringBuilder sb = new SpannableStringBuilder(digit);
        if (sub.length() > 0) {
            int start = sb.length();
            sb.append("\n").append(sub);
            sb.setSpan(new RelativeSizeSpan(0.38f), start, sb.length(), 0);
            sb.setSpan(new ForegroundColorSpan(0xFFA9B5AE), start, sb.length(), 0);
        }
        return sb;
    }

    private void buildKeypad() {
        LinearLayout grid = (LinearLayout) findViewById(R.id.keypadGrid);
        String[][] digits = {
                {"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}
        };
        String[][] subs = {
                {"oo", "ABC", "DEF"}, {"GHI", "JKL", "MNO"}, {"PQRS", "TUV", "WXYZ"}, {"", "+", ""}
        };

        View.OnClickListener keyListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Object tag = v.getTag();
                if (tag != null) appendDigit(tag.toString(), v);
            }
        };

        for (int r = 0; r < digits.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            grid.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            for (int c = 0; c < digits[r].length; c++) {
                TextView key = new TextView(this);
                key.setText(keyLabel(digits[r][c], subs[r][c]));
                key.setTag(digits[r][c]);
                key.setTextSize(32);
                key.setTextColor(0xFFE3EAE5);
                key.setGravity(Gravity.CENTER);
                key.setBackgroundResource(R.drawable.key_pill);
                key.setClickable(true);
                key.setFocusable(true);
                key.setOnClickListener(keyListener);
                if ("0".equals(digits[r][c])) {
                    key.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View v) {
                            appendDigit("+", v);
                            return true;
                        }
                    });
                }

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                int m = dp(4);
                lp.setMargins(m, m, m, m);
                row.addView(key, lp);
            }
        }
    }

    private void appendDigit(String k, View v) {
        if (dial.length() >= 30) return;
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        playTone(k);
        dial.append(k);
        updateDialDisplay();
    }

    private void playTone(String k) {
        try {
            if (toneGen == null) toneGen = new ToneGenerator(AudioManager.STREAM_DTMF, 70);
            char ch = k.charAt(0);
            int tone;
            if (ch >= '0' && ch <= '9') tone = ToneGenerator.TONE_DTMF_0 + (ch - '0');
            else if (ch == '*') tone = ToneGenerator.TONE_DTMF_S;
            else if (ch == '#') tone = ToneGenerator.TONE_DTMF_P;
            else return;
            toneGen.startTone(tone, 90);
        } catch (Exception ignored) {
        }
    }

    private void updateDialDisplay() {
        txtDial.setText(dial.toString());
        btnBackspace.setVisibility(dial.length() > 0 ? View.VISIBLE : View.INVISIBLE);
        refreshSuggestions();
    }

    /** اقتراحات أعلى لوحة المفاتيح: جهات تطابق الرقم المكتوب، أو آخر المتصل بهم */
    private void refreshSuggestions() {
        suggestList.removeAllViews();
        List<Entry> found = new ArrayList<Entry>();
        String d = Util.digitsOnly(dial.toString());

        if (d.length() > 0) {
            for (int i = 0; i < allContacts.size() && found.size() < 5; i++) {
                if (allContacts.get(i).digits.contains(d)) found.add(allContacts.get(i));
            }
        } else {
            Set<String> seen = new HashSet<String>();
            for (int i = 0; i < recents.size() && found.size() < 3; i++) {
                Entry e = recents.get(i);
                if (e.name.length() == 0) continue;
                if (seen.add(e.digits)) found.add(e);
            }
        }

        txtSuggestLabel.setVisibility(found.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < found.size(); i++) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_row, suggestList, false);
            int shape = found.size() == 1 ? SHAPE_SINGLE
                    : (i == 0 ? SHAPE_TOP : (i == found.size() - 1 ? SHAPE_BOTTOM : SHAPE_MID));
            bindEntry(row, found.get(i), shape);
            final String number = found.get(i).number;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    placeCall(number);
                }
            });
            suggestList.addView(row);
        }
    }

    /** يفتح لوحة المفاتيح مملوءة عند فتح التطبيق من رابط tel: */
    private void handleDialIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri data = intent.getData();
        if ((Intent.ACTION_DIAL.equals(action) || Intent.ACTION_VIEW.equals(action))
                && data != null && "tel".equals(data.getScheme())) {
            String num = data.getSchemeSpecificPart();
            dial.setLength(0);
            if (num != null) {
                for (int i = 0; i < num.length() && dial.length() < 30; i++) {
                    char ch = num.charAt(i);
                    if ((ch >= '0' && ch <= '9') || ch == '+' || ch == '*' || ch == '#') dial.append(ch);
                }
            }
            showPage(PAGE_KEYPAD);
            updateDialDisplay();
        }
    }

    // ------------------------------------------------------------------ permissions

    private boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBasicPermissions() {
        List<String> wanted = new ArrayList<String>();
        wanted.add(Manifest.permission.CALL_PHONE);
        wanted.add(Manifest.permission.READ_CONTACTS);
        wanted.add(Manifest.permission.READ_CALL_LOG);
        wanted.add(Manifest.permission.READ_PHONE_STATE);
        wanted.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS);

        List<String> need = new ArrayList<String>();
        for (int i = 0; i < wanted.size(); i++) {
            if (!hasPerm(wanted.get(i))) need.add(wanted.get(i));
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            loadContacts();
            loadRecents();
        } else if (requestCode == REQ_CALL) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted && pendingNumber != null) {
                placeCall(pendingNumber);
            } else {
                Toast.makeText(this, R.string.call_permission_needed, Toast.LENGTH_SHORT).show();
            }
            pendingNumber = null;
        }
    }

    // ------------------------------------------------------------------ data loading

    private boolean sameNumber(String a, String b) {
        if (a.length() == 0 || b.length() == 0) return false;
        if (a.equals(b)) return true;
        if (a.length() >= 9 && b.length() >= 9) {
            return a.substring(a.length() - 9).equals(b.substring(b.length() - 9));
        }
        return false;
    }

    private String findNameByNumber(String number) {
        String d = Util.digitsOnly(number);
        if (d.length() < 3) return null;
        for (int i = 0; i < allContacts.size(); i++) {
            if (sameNumber(allContacts.get(i).digits, d)) return allContacts.get(i).name;
        }
        return null;
    }

    private void resolveRecentNames() {
        for (int i = 0; i < recents.size(); i++) {
            Entry e = recents.get(i);
            if (e.name.length() == 0) {
                String n = findNameByNumber(e.number);
                if (n != null) e.name = n;
            }
        }
    }

    private void loadContacts() {
        if (!hasPerm(Manifest.permission.READ_CONTACTS)) {
            rebuildContacts();
            rebuildHome();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Entry> loaded = new ArrayList<Entry>();
                Set<String> seen = new HashSet<String>();
                Cursor cursor = null;
                try {
                    cursor = getContentResolver().query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{
                                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                                    ContactsContract.CommonDataKinds.Phone.STARRED,
                                    ContactsContract.CommonDataKinds.Phone.TYPE,
                                    ContactsContract.CommonDataKinds.Phone.LABEL
                            },
                            null, null, null);
                    if (cursor != null) {
                        int iName = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                        int iNum = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        int iStar = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED);
                        int iType = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE);
                        int iLabel = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL);
                        while (cursor.moveToNext()) {
                            String name = iName >= 0 ? cursor.getString(iName) : null;
                            String num = iNum >= 0 ? cursor.getString(iNum) : null;
                            if (num == null || num.length() == 0) continue;
                            if (name == null) name = "";
                            String digits = Util.digitsOnly(num);
                            if (!seen.add(name + "|" + digits)) continue;

                            Entry e = new Entry();
                            e.name = name;
                            e.number = num;
                            e.digits = digits;
                            e.starred = iStar >= 0 && cursor.getInt(iStar) == 1;
                            try {
                                int t = iType >= 0 ? cursor.getInt(iType) : 0;
                                String custom = iLabel >= 0 ? cursor.getString(iLabel) : null;
                                CharSequence lab = ContactsContract.CommonDataKinds.Phone
                                        .getTypeLabel(getResources(), t, custom);
                                e.label = lab == null ? "" : lab.toString();
                            } catch (Exception ignored) {
                            }
                            loaded.add(e);
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (cursor != null) cursor.close();
                }

                Collections.sort(loaded, new Comparator<Entry>() {
                    @Override
                    public int compare(Entry a, Entry b) {
                        return a.name.compareToIgnoreCase(b.name);
                    }
                });

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        allContacts.clear();
                        allContacts.addAll(loaded);
                        resolveRecentNames();
                        rebuildContacts();
                        rebuildHome();
                        if (currentPage == PAGE_KEYPAD) refreshSuggestions();
                    }
                });
            }
        }).start();
    }

    private void loadRecents() {
        if (!hasPerm(Manifest.permission.READ_CALL_LOG)) {
            rebuildHome();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Entry> loaded = new ArrayList<Entry>();
                Cursor cursor = null;
                try {
                    cursor = getContentResolver().query(
                            CallLog.Calls.CONTENT_URI, null, null, null,
                            CallLog.Calls.DATE + " DESC");
                    if (cursor != null) {
                        int iNum = cursor.getColumnIndex(CallLog.Calls.NUMBER);
                        int iName = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME);
                        int iType = cursor.getColumnIndex(CallLog.Calls.TYPE);
                        int iDate = cursor.getColumnIndex(CallLog.Calls.DATE);
                        int iGeo = cursor.getColumnIndex(CallLog.Calls.GEOCODED_LOCATION);
                        int iLab = cursor.getColumnIndex(CallLog.Calls.CACHED_NUMBER_LABEL);
                        int count = 0;
                        while (count < 120 && cursor.moveToNext()) {
                            String num = iNum >= 0 ? cursor.getString(iNum) : null;
                            if (num == null || num.length() == 0) continue;
                            String name = iName >= 0 ? cursor.getString(iName) : null;
                            String geo = iGeo >= 0 ? cursor.getString(iGeo) : null;
                            String lab = iLab >= 0 ? cursor.getString(iLab) : null;
                            int t = iType >= 0 ? cursor.getInt(iType) : 1;

                            Entry e = new Entry();
                            e.number = num;
                            e.digits = Util.digitsOnly(num);
                            e.name = name == null ? "" : name;
                            e.place = geo == null ? "" : geo;
                            e.label = lab == null ? "" : lab;
                            e.date = iDate >= 0 ? cursor.getLong(iDate) : 0L;
                            if (t == CallLog.Calls.OUTGOING_TYPE) e.type = TYPE_OUT;
                            else if (t == CallLog.Calls.MISSED_TYPE || t == CallLog.Calls.REJECTED_TYPE) {
                                e.type = TYPE_MISSED;
                            } else e.type = TYPE_IN;
                            loaded.add(e);
                            count++;
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (cursor != null) cursor.close();
                }

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        recents.clear();
                        recents.addAll(loaded);
                        resolveRecentNames();
                        rebuildHome();
                        if (currentPage == PAGE_KEYPAD) refreshSuggestions();
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ list building

    private boolean matches(Entry e, String q) {
        if (q.length() == 0) return true;
        String ql = q.toLowerCase(Locale.getDefault());
        String qd = Util.digitsOnly(q);
        if (e.name.toLowerCase(Locale.getDefault()).contains(ql)) return true;
        return qd.length() > 0 && e.digits.contains(qd);
    }

    private void addSection(List<Row> out, String header, List<Entry> items) {
        if (items.isEmpty()) return;
        Row h = new Row();
        h.header = header;
        out.add(h);
        for (int i = 0; i < items.size(); i++) {
            Row r = new Row();
            r.entry = items.get(i);
            if (items.size() == 1) r.shape = SHAPE_SINGLE;
            else if (i == 0) r.shape = SHAPE_TOP;
            else if (i == items.size() - 1) r.shape = SHAPE_BOTTOM;
            else r.shape = SHAPE_MID;
            out.add(r);
        }
    }

    private String dayLabel(long date) {
        if (DateUtils.isToday(date)) return getString(R.string.today);
        if (DateUtils.isToday(date + DateUtils.DAY_IN_MILLIS)) return getString(R.string.yesterday);
        return DateUtils.formatDateTime(this, date,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
    }

    private void rebuildHome() {
        List<Row> out = new ArrayList<Row>();
        if (homeQuery.length() == 0) {
            String lastKey = null;
            List<Entry> bucket = new ArrayList<Entry>();
            for (int i = 0; i < recents.size(); i++) {
                Entry e = recents.get(i);
                String key = dayLabel(e.date);
                if (lastKey != null && !key.equals(lastKey)) {
                    addSection(out, lastKey, bucket);
                    bucket = new ArrayList<Entry>();
                }
                lastKey = key;
                bucket.add(e);
            }
            if (lastKey != null) addSection(out, lastKey, bucket);
        } else {
            List<Entry> cs = new ArrayList<Entry>();
            for (int i = 0; i < allContacts.size() && cs.size() < 30; i++) {
                if (matches(allContacts.get(i), homeQuery)) cs.add(allContacts.get(i));
            }
            List<Entry> rs = new ArrayList<Entry>();
            for (int i = 0; i < recents.size() && rs.size() < 30; i++) {
                if (matches(recents.get(i), homeQuery)) rs.add(recents.get(i));
            }
            addSection(out, getString(R.string.section_contacts), cs);
            addSection(out, getString(R.string.section_recents), rs);
        }
        homeRows.clear();
        homeRows.addAll(out);
        homeAdapter.notifyDataSetChanged();

        if (out.isEmpty()) {
            txtEmptyHome.setVisibility(View.VISIBLE);
            txtEmptyHome.setText(!hasPerm(Manifest.permission.READ_CALL_LOG) && homeQuery.length() == 0
                    ? R.string.empty_no_calllog_perm : R.string.empty_recents);
        } else {
            txtEmptyHome.setVisibility(View.GONE);
        }
    }

    private void rebuildContacts() {
        List<Row> out = new ArrayList<Row>();
        String lastKey = null;
        List<Entry> bucket = new ArrayList<Entry>();
        for (int i = 0; i < allContacts.size(); i++) {
            Entry e = allContacts.get(i);
            if (!matches(e, contactQuery)) continue;
            String key = "#";
            if (e.name.length() > 0) {
                char ch = Character.toUpperCase(e.name.charAt(0));
                if (Character.isLetter(ch)) key = String.valueOf(ch);
            }
            if (lastKey != null && !key.equals(lastKey)) {
                addSection(out, lastKey, bucket);
                bucket = new ArrayList<Entry>();
            }
            lastKey = key;
            bucket.add(e);
        }
        if (lastKey != null) addSection(out, lastKey, bucket);

        contactRows.clear();
        contactRows.addAll(out);
        contactAdapter.notifyDataSetChanged();

        if (out.isEmpty()) {
            txtEmptyContacts.setVisibility(View.VISIBLE);
            txtEmptyContacts.setText(!hasPerm(Manifest.permission.READ_CONTACTS)
                    ? R.string.empty_no_contacts_perm : R.string.empty_contacts);
        } else {
            txtEmptyContacts.setVisibility(View.GONE);
        }
    }

    private void setupLists() {
        homeAdapter = new RowAdapter(homeRows);
        contactAdapter = new RowAdapter(contactRows);

        ListView listHome = (ListView) findViewById(R.id.listHome);
        ListView listContacts = (ListView) findViewById(R.id.listContacts);
        listHome.setAdapter(homeAdapter);
        listContacts.setAdapter(contactAdapter);

        listHome.setOnItemClickListener(rowClick(homeRows));
        listContacts.setOnItemClickListener(rowClick(contactRows));
        listHome.setOnItemLongClickListener(rowLongClick(homeRows));
        listContacts.setOnItemLongClickListener(rowLongClick(contactRows));
    }

    private AdapterView.OnItemClickListener rowClick(final List<Row> rows) {
        return new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < rows.size() && rows.get(position).entry != null) {
                    placeCall(rows.get(position).entry.number);
                }
            }
        };
    }

    /** ضغطة مطولة: انسخ الرقم إلى لوحة المفاتيح لتعديله */
    private AdapterView.OnItemLongClickListener rowLongClick(final List<Row> rows) {
        return new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < rows.size() && rows.get(position).entry != null) {
                    dial.setLength(0);
                    dial.append(rows.get(position).entry.number.replace(" ", ""));
                    showPage(PAGE_KEYPAD);
                    updateDialDisplay();
                }
                return true;
            }
        };
    }

    private class RowAdapter extends BaseAdapter {
        private final List<Row> rows;

        RowAdapter(List<Row> rows) {
            this.rows = rows;
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).header != null ? 0 : 1;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return rows.get(position).entry != null;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row r = rows.get(position);
            if (r.header != null) {
                View v = convertView;
                if (v == null) {
                    v = LayoutInflater.from(MainActivity.this)
                            .inflate(R.layout.item_header, parent, false);
                }
                ((TextView) v).setText(r.header);
                return v;
            }
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_row, parent, false);
            }
            bindEntry(v, r.entry, r.shape);
            return v;
        }
    }

    private String subtitleFor(Entry e) {
        if (e.type == TYPE_CONTACT) {
            return e.label.length() > 0 ? e.label + "  " + e.number : e.number;
        }
        String arrow = e.type == TYPE_OUT ? "↗  " : "↙  ";
        String when;
        long now = System.currentTimeMillis();
        if (now - e.date < DateUtils.DAY_IN_MILLIS && now >= e.date) {
            when = DateUtils.getRelativeTimeSpanString(e.date, now, DateUtils.MINUTE_IN_MILLIS).toString();
        } else {
            when = DateUtils.formatDateTime(this, e.date,
                    DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_WEEKDAY);
        }
        String tail = e.place.length() > 0 ? e.place : e.label;
        return arrow + when + (tail.length() > 0 ? "  •  " + tail : "");
    }

    private void bindEntry(View row, Entry e, int shape) {
        View card = row.findViewById(R.id.rowCard);
        int bg = R.drawable.row_single;
        if (shape == SHAPE_TOP) bg = R.drawable.row_top;
        else if (shape == SHAPE_MID) bg = R.drawable.row_mid;
        else if (shape == SHAPE_BOTTOM) bg = R.drawable.row_bottom;
        card.setBackgroundResource(bg);

        boolean hasName = e.name.length() > 0;
        String title = hasName ? e.name : e.number;

        TextView avatar = (TextView) row.findViewById(R.id.txtAvatar);
        View person = row.findViewById(R.id.imgPerson);
        View box = row.findViewById(R.id.avatarBox);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(Util.colorForName(e.name));
        box.setBackground(gd);
        if (hasName) {
            avatar.setText(e.name.substring(0, 1).toUpperCase());
            person.setVisibility(View.GONE);
        } else {
            avatar.setText("");
            person.setVisibility(View.VISIBLE);
        }

        TextView name = (TextView) row.findViewById(R.id.txtName);
        TextView sub = (TextView) row.findViewById(R.id.txtSub);
        name.setText(title);
        sub.setText(subtitleFor(e));
        name.setTextColor(e.type == TYPE_MISSED ? 0xFFFF8A8A : 0xFFE3EAE5);
        row.findViewById(R.id.imgCall).setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ calling

    private void placeCall(String number) {
        if (number == null || number.trim().length() == 0) {
            Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            return;
        }
        String n = number.trim();
        if (!hasPerm(Manifest.permission.CALL_PHONE)) {
            pendingNumber = n;
            requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQ_CALL);
            return;
        }
        Uri uri = Uri.fromParts("tel", n, null);
        try {
            TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
            tm.placeCall(uri, new Bundle());
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_CALL, uri));
            } catch (Exception e2) {
                Toast.makeText(this, R.string.call_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void confirmClearLog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_log_title)
                .setMessage(R.string.clear_log_msg)
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        clearCallLog();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void clearCallLog() {
        if (!hasPerm(Manifest.permission.WRITE_CALL_LOG)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_CALL_LOG}, REQ_WRITE_LOG);
            Toast.makeText(this, R.string.log_clear_failed, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            getContentResolver().delete(CallLog.Calls.CONTENT_URI, null, null);
            Toast.makeText(this, R.string.log_cleared, Toast.LENGTH_SHORT).show();
            loadRecents();
        } catch (Exception e) {
            Toast.makeText(this, R.string.log_clear_failed, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ default dialer

    private void updateDefaultStatus() {
        if (txtDefaultStatus == null) return;
        txtDefaultStatus.setText(Util.isDefaultDialer(this)
                ? R.string.default_is_set : R.string.default_not_set);
    }

    private void requestDefaultDialer() {
        try {
            RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                    updateDefaultStatus();
                    return;
                }
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, R.string.default_failed, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ background video

    private void pickVideo() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_VIDEO);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("video/*");
                startActivityForResult(i, REQ_VIDEO);
            } catch (Exception e2) {
                Toast.makeText(this, R.string.video_pick_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VIDEO && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            prefs.edit().putString(Util.KEY_VIDEO, uri.toString()).apply();
            loadPreview();
        } else if (requestCode == REQ_ROLE) {
            updateDefaultStatus();
        }
    }

    private void loadPreview() {
        String saved = prefs.getString(Util.KEY_VIDEO, null);
        if (saved == null) {
            videoPreview.setVisibility(View.GONE);
            txtVideoName.setText(R.string.video_none);
            return;
        }
        try {
            videoPreview.setVisibility(View.VISIBLE);
            videoPreview.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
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
            videoPreview.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    videoPreview.setVisibility(View.GONE);
                    txtVideoName.setText(R.string.video_none);
                    return true;
                }
            });
            videoPreview.setVideoURI(Uri.parse(saved));
            txtVideoName.setText(R.string.video_selected);
        } catch (Exception e) {
            videoPreview.setVisibility(View.GONE);
            txtVideoName.setText(R.string.video_none);
        }
    }

    // ------------------------------------------------------------------ speech test

    private void testSpeech() {
        if (speaker != null && speaker.isReady()) {
            speaker.speak(getString(R.string.tts_test_text));
        } else {
            Toast.makeText(this, R.string.tts_unavailable, Toast.LENGTH_SHORT).show();
        }
    }
}
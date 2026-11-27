package com.example.oneuidialer;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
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

    private static final String PREFS = "oneui_dialer_prefs";
    private static final String KEY_VIDEO = "bg_video_uri";
    private static final String KEY_TTS = "tts_enabled";
    private static final String KEY_CARD = "show_call_card";

    private static final int MODE_ALL = 0;
    private static final int MODE_RECENT = 1;
    private static final int MODE_FAV = 2;

    private static final int TYPE_CONTACT = 0;
    private static final int TYPE_IN = 1;
    private static final int TYPE_OUT = 2;
    private static final int TYPE_MISSED = 3;

    /** سجل واحد: جهة اتصال أو مكالمة حديثة */
    static class Entry {
        String name = "";
        String number = "";
        String digits = "";
        boolean starred;
        int type = TYPE_CONTACT;
        long date;
    }

    private final List<Entry> allContacts = new ArrayList<Entry>();
    private final List<Entry> recents = new ArrayList<Entry>();
    private final List<Entry> shown = new ArrayList<Entry>();
    private EntryAdapter adapter;

    private final View[] pages = new View[3];
    private final TextView[] navItems = new TextView[3];
    private int currentPage = 0;

    private int mode = MODE_ALL;
    private String query = "";
    private final StringBuilder dial = new StringBuilder();

    private TextView txtTitle, txtDial, txtDialName, txtEmpty, txtVideoName;
    private TextView tabAll, tabRecent, tabFav;
    private TextView cardAvatar, cardName, cardNumber;
    private View drawerOverlay, callCard;
    private VideoView videoPreview, videoCard;
    private Switch switchTts, switchCard;

    private SharedPreferences prefs;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private ToneGenerator toneGen;

    private String cardNumberValue, cardNameValue;
    private String pendingNumber, pendingName;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        bindViews();
        buildKeypad();
        setupList();
        setupTts();
        loadPreview();

        showPage(0);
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
        try {
            if (currentPage == 2 && videoPreview.getVisibility() == View.VISIBLE) videoPreview.start();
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
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) {
        }
        try {
            if (toneGen != null) toneGen.release();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (callCard.getVisibility() == View.VISIBLE) {
            hideCallCard();
        } else if (drawerOverlay.getVisibility() == View.VISIBLE) {
            closeDrawer();
        } else if (currentPage != 0) {
            showPage(0);
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ views

    private void bindViews() {
        txtTitle = (TextView) findViewById(R.id.txtTitle);
        txtDial = (TextView) findViewById(R.id.txtDial);
        txtDialName = (TextView) findViewById(R.id.txtDialName);
        txtEmpty = (TextView) findViewById(R.id.txtEmpty);
        txtVideoName = (TextView) findViewById(R.id.txtVideoName);
        tabAll = (TextView) findViewById(R.id.tabAll);
        tabRecent = (TextView) findViewById(R.id.tabRecent);
        tabFav = (TextView) findViewById(R.id.tabFav);
        cardAvatar = (TextView) findViewById(R.id.cardAvatar);
        cardName = (TextView) findViewById(R.id.cardName);
        cardNumber = (TextView) findViewById(R.id.cardNumber);
        drawerOverlay = findViewById(R.id.drawerOverlay);
        callCard = findViewById(R.id.callCard);
        videoPreview = (VideoView) findViewById(R.id.videoPreview);
        videoCard = (VideoView) findViewById(R.id.videoCard);
        switchTts = (Switch) findViewById(R.id.switchTts);
        switchCard = (Switch) findViewById(R.id.switchCard);

        pages[0] = findViewById(R.id.pageContacts);
        pages[1] = findViewById(R.id.pageKeypad);
        pages[2] = findViewById(R.id.pageSettings);

        navItems[0] = (TextView) findViewById(R.id.navContacts);
        navItems[1] = (TextView) findViewById(R.id.navKeypad);
        navItems[2] = (TextView) findViewById(R.id.navSettings);

        int[] clickable = {
                R.id.btnMenu, R.id.drawerOverlay, R.id.drawerContacts, R.id.drawerKeypad,
                R.id.drawerSettings, R.id.navContacts, R.id.navKeypad, R.id.navSettings,
                R.id.tabAll, R.id.tabRecent, R.id.tabFav, R.id.btnCall, R.id.btnBackspace,
                R.id.btnDefaultDialer, R.id.btnPickVideo, R.id.btnClearVideo, R.id.btnTestTts,
                R.id.btnCardCall, R.id.btnCardCancel
        };
        for (int i = 0; i < clickable.length; i++) {
            findViewById(clickable[i]).setOnClickListener(this);
        }

        findViewById(R.id.btnBackspace).setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                dial.setLength(0);
                updateDialDisplay();
                return true;
            }
        });

        EditText edtSearch = (EditText) findViewById(R.id.edtSearch);
        edtSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s == null ? "" : s.toString().trim();
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        switchTts.setChecked(prefs.getBoolean(KEY_TTS, false));
        switchTts.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                prefs.edit().putBoolean(KEY_TTS, checked).apply();
            }
        });

        switchCard.setChecked(prefs.getBoolean(KEY_CARD, true));
        switchCard.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                prefs.edit().putBoolean(KEY_CARD, checked).apply();
            }
        });

        updateTabs();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.btnMenu) {
            openDrawer();
        } else if (id == R.id.drawerOverlay) {
            closeDrawer();
        } else if (id == R.id.drawerContacts || id == R.id.navContacts) {
            showPage(0);
            closeDrawer();
        } else if (id == R.id.drawerKeypad || id == R.id.navKeypad) {
            showPage(1);
            closeDrawer();
        } else if (id == R.id.drawerSettings || id == R.id.navSettings) {
            showPage(2);
            closeDrawer();
        } else if (id == R.id.tabAll) {
            setMode(MODE_ALL);
        } else if (id == R.id.tabRecent) {
            setMode(MODE_RECENT);
        } else if (id == R.id.tabFav) {
            setMode(MODE_FAV);
        } else if (id == R.id.btnCall) {
            if (dial.length() == 0) {
                Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            } else {
                String number = dial.toString();
                placeCall(number, findNameByNumber(number));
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
            prefs.edit().remove(KEY_VIDEO).apply();
            try {
                videoPreview.stopPlayback();
            } catch (Exception ignored) {
            }
            loadPreview();
        } else if (id == R.id.btnTestTts) {
            speak(getString(R.string.tts_test_text), true);
        } else if (id == R.id.btnCardCall) {
            String n = cardNumberValue;
            String nm = cardNameValue;
            hideCallCard();
            performCall(n, nm);
        } else if (id == R.id.btnCardCancel) {
            hideCallCard();
        }
    }

    private void showPage(int index) {
        currentPage = index;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
            navItems[i].setBackgroundResource(i == index ? R.drawable.pill_nav_active : 0);
        }
        if (index == 0) txtTitle.setText(R.string.title_contacts);
        else if (index == 1) txtTitle.setText(R.string.title_keypad);
        else txtTitle.setText(R.string.title_settings);

        hideKeyboard();
        if (index == 2) {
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

    private void setMode(int newMode) {
        mode = newMode;
        updateTabs();
        applyFilter();
    }

    private void updateTabs() {
        tabAll.setBackgroundResource(mode == MODE_ALL ? R.drawable.pill_nav_active : 0);
        tabRecent.setBackgroundResource(mode == MODE_RECENT ? R.drawable.pill_nav_active : 0);
        tabFav.setBackgroundResource(mode == MODE_FAV ? R.drawable.pill_nav_active : 0);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------------ keypad

    private void buildKeypad() {
        LinearLayout grid = (LinearLayout) findViewById(R.id.keypadGrid);
        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"*", "0", "#"}
        };

        View.OnClickListener keyListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Object tag = v.getTag();
                if (tag != null && dial.length() < 30) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    playTone(tag.toString());
                    dial.append(tag.toString());
                    updateDialDisplay();
                }
            }
        };

        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            grid.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            for (int c = 0; c < rows[r].length; c++) {
                TextView key = new TextView(this);
                key.setText(rows[r][c]);
                key.setTag(rows[r][c]);
                key.setTextSize(28);
                key.setTextColor(0xFFFFFFFF);
                key.setGravity(Gravity.CENTER);
                key.setBackgroundResource(R.drawable.pill_key_dark);
                key.setClickable(true);
                key.setFocusable(true);
                key.setOnClickListener(keyListener);

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                int m = dp(5);
                lp.setMargins(m, m, m, m);
                row.addView(key, lp);
            }
        }
    }

    private void playTone(String k) {
        try {
            if (toneGen == null) toneGen = new ToneGenerator(AudioManager.STREAM_DTMF, 70);
            char ch = k.charAt(0);
            int tone;
            if (ch >= '0' && ch <= '9') tone = ToneGenerator.TONE_DTMF_0 + (ch - '0');
            else if (ch == '*') tone = ToneGenerator.TONE_DTMF_S;
            else tone = ToneGenerator.TONE_DTMF_P;
            toneGen.startTone(tone, 90);
        } catch (Exception ignored) {
        }
    }

    private void updateDialDisplay() {
        txtDial.setText(dial.toString());
        String found = dial.length() >= 3 ? findNameByNumber(dial.toString()) : null;
        txtDialName.setText(found == null ? "" : found);
    }

    /** يملأ لوحة المفاتيح عند فتح التطبيق من رابط tel: أو من تطبيق آخر */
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
            updateDialDisplay();
            showPage(1);
        }
    }

    // ------------------------------------------------------------------ list / data

    private void setupList() {
        adapter = new EntryAdapter();
        ListView list = (ListView) findViewById(R.id.listContacts);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < shown.size()) {
                    Entry e = shown.get(position);
                    placeCall(e.number, e.name);
                }
            }
        });
        // ضغطة مطولة: انسخ الرقم إلى لوحة المفاتيح لتعديله قبل الاتصال
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < shown.size()) {
                    dial.setLength(0);
                    dial.append(shown.get(position).number.replace(" ", ""));
                    updateDialDisplay();
                    showPage(1);
                }
                return true;
            }
        });
    }

    private boolean hasPerm(String p) {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBasicPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        String[] wanted = {
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_PHONE_STATE
        };
        List<String> need = new ArrayList<String>();
        for (int i = 0; i < wanted.length; i++) {
            if (!hasPerm(wanted[i])) need.add(wanted[i]);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
        }
    }

    private String digitsOnly(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') sb.append(ch);
        }
        return sb.toString();
    }

    private boolean sameNumber(String a, String b) {
        if (a.length() == 0 || b.length() == 0) return false;
        if (a.equals(b)) return true;
        if (a.length() >= 9 && b.length() >= 9) {
            return a.substring(a.length() - 9).equals(b.substring(b.length() - 9));
        }
        return false;
    }

    /** يرجع اسم جهة الاتصال لهذا الرقم أو null إن لم توجد */
    private String findNameByNumber(String number) {
        String d = digitsOnly(number);
        if (d.length() < 3) return null;
        for (int i = 0; i < allContacts.size(); i++) {
            Entry c = allContacts.get(i);
            if (sameNumber(c.digits, d)) return c.name;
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
            applyFilter();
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
                                    ContactsContract.CommonDataKinds.Phone.STARRED
                            },
                            null, null, null);
                    if (cursor != null) {
                        int iName = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                        int iNum = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        int iStar = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED);
                        while (cursor.moveToNext()) {
                            String name = iName >= 0 ? cursor.getString(iName) : null;
                            String num = iNum >= 0 ? cursor.getString(iNum) : null;
                            if (num == null || num.length() == 0) continue;
                            if (name == null) name = "";
                            String digits = digitsOnly(num);
                            // منع التكرار (نفس الاسم والرقم من حسابات مختلفة)
                            if (!seen.add(name + "|" + digits)) continue;

                            Entry e = new Entry();
                            e.name = name;
                            e.number = num;
                            e.digits = digits;
                            e.starred = iStar >= 0 && cursor.getInt(iStar) == 1;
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
                        applyFilter();
                    }
                });
            }
        }).start();
    }

    private void loadRecents() {
        if (!hasPerm(Manifest.permission.READ_CALL_LOG)) {
            applyFilter();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Entry> loaded = new ArrayList<Entry>();
                Cursor cursor = null;
                try {
                    cursor = getContentResolver().query(
                            CallLog.Calls.CONTENT_URI,
                            new String[]{
                                    CallLog.Calls.NUMBER,
                                    CallLog.Calls.CACHED_NAME,
                                    CallLog.Calls.TYPE,
                                    CallLog.Calls.DATE
                            },
                            null, null, CallLog.Calls.DATE + " DESC");
                    if (cursor != null) {
                        int iNum = cursor.getColumnIndex(CallLog.Calls.NUMBER);
                        int iName = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME);
                        int iType = cursor.getColumnIndex(CallLog.Calls.TYPE);
                        int iDate = cursor.getColumnIndex(CallLog.Calls.DATE);
                        int count = 0;
                        while (count < 100 && cursor.moveToNext()) {
                            String num = iNum >= 0 ? cursor.getString(iNum) : null;
                            if (num == null || num.length() == 0) continue;
                            String name = iName >= 0 ? cursor.getString(iName) : null;
                            int t = iType >= 0 ? cursor.getInt(iType) : 1;

                            Entry e = new Entry();
                            e.number = num;
                            e.digits = digitsOnly(num);
                            e.name = name == null ? "" : name;
                            e.date = iDate >= 0 ? cursor.getLong(iDate) : 0L;
                            if (t == CallLog.Calls.OUTGOING_TYPE) e.type = TYPE_OUT;
                            else if (t == CallLog.Calls.MISSED_TYPE || t == 5) e.type = TYPE_MISSED;
                            else e.type = TYPE_IN;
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
                        applyFilter();
                    }
                });
            }
        }).start();
    }

    private void applyFilter() {
        shown.clear();
        List<Entry> source = (mode == MODE_RECENT) ? recents : allContacts;
        String q = query.toLowerCase(Locale.getDefault());
        String qd = digitsOnly(query);
        for (int i = 0; i < source.size(); i++) {
            Entry e = source.get(i);
            if (mode == MODE_FAV && !e.starred) continue;
            if (q.length() > 0) {
                boolean byName = e.name.toLowerCase(Locale.getDefault()).contains(q);
                boolean byNumber = qd.length() > 0 && e.digits.contains(qd);
                if (!byName && !byNumber) continue;
            }
            shown.add(e);
        }
        adapter.notifyDataSetChanged();
        updateEmptyText();
    }

    private void updateEmptyText() {
        if (!shown.isEmpty()) {
            txtEmpty.setVisibility(View.GONE);
            return;
        }
        txtEmpty.setVisibility(View.VISIBLE);
        if (mode == MODE_RECENT) {
            txtEmpty.setText(hasPerm(Manifest.permission.READ_CALL_LOG)
                    ? R.string.empty_recents : R.string.empty_no_calllog_permission);
        } else if (!hasPerm(Manifest.permission.READ_CONTACTS)) {
            txtEmpty.setText(R.string.empty_no_permission);
        } else if (mode == MODE_FAV) {
            txtEmpty.setText(R.string.empty_favorites);
        } else {
            txtEmpty.setText(R.string.empty_contacts);
        }
    }

    private class EntryAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(MainActivity.this)
                        .inflate(R.layout.item_contact, parent, false);
            }
            Entry e = shown.get(position);
            TextView avatar = (TextView) row.findViewById(R.id.txtAvatar);
            TextView name = (TextView) row.findViewById(R.id.txtName);
            TextView number = (TextView) row.findViewById(R.id.txtNumber);

            String title = e.name.length() > 0 ? e.name : e.number;
            avatar.setText(title.substring(0, 1).toUpperCase());
            name.setText(title);

            if (e.type == TYPE_CONTACT) {
                number.setText(e.number);
                number.setTextColor(0xFF9A9AA2);
            } else {
                String arrow = e.type == TYPE_OUT ? "↗ " : "↙ ";
                String when = DateUtils.getRelativeTimeSpanString(
                        e.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString();
                number.setText(arrow + e.number + "  ·  " + when);
                number.setTextColor(e.type == TYPE_MISSED ? 0xFFFF6B6B : 0xFF9A9AA2);
            }
            return row;
        }
    }

    // ------------------------------------------------------------------ calling

    /** نقطة الدخول: تعرض بطاقة الاتصال (إن كانت مفعلة) ثم تتصل */
    private void placeCall(String number, String displayName) {
        if (number == null || number.trim().length() == 0) {
            Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            return;
        }
        if (prefs.getBoolean(KEY_CARD, true)) {
            showCallCard(number.trim(), displayName);
        } else {
            performCall(number.trim(), displayName);
        }
    }

    private void performCall(String number, String displayName) {
        if (number == null || number.length() == 0) return;
        if (!hasPerm(Manifest.permission.CALL_PHONE)) {
            pendingNumber = number;
            pendingName = displayName;
            if (Build.VERSION.SDK_INT >= 23) {
                requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQ_CALL);
            }
            return;
        }

        if (prefs.getBoolean(KEY_TTS, false)) {
            String who = (displayName == null || displayName.length() == 0) ? number : displayName;
            speak(getString(R.string.tts_calling, who), false);
        }

        try {
            Intent i = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.call_failed, Toast.LENGTH_SHORT).show();
        }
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
                performCall(pendingNumber, pendingName);
            } else {
                Toast.makeText(this, R.string.call_permission_needed, Toast.LENGTH_SHORT).show();
            }
            pendingNumber = null;
            pendingName = null;
        }
    }

    // ------------------------------------------------------------------ call card

    private void showCallCard(String number, String name) {
        hideKeyboard();
        closeDrawer();
        cardNumberValue = number;
        cardNameValue = name;

        boolean hasName = name != null && name.length() > 0;
        String title = hasName ? name : number;
        cardAvatar.setText(title.substring(0, 1).toUpperCase());
        cardName.setText(title);
        cardNumber.setText(hasName ? number : "");

        callCard.setVisibility(View.VISIBLE);
        startCardVideo();
    }

    private void hideCallCard() {
        callCard.setVisibility(View.GONE);
        try {
            videoCard.stopPlayback();
        } catch (Exception ignored) {
        }
        videoCard.setVisibility(View.GONE);
    }

    private void startCardVideo() {
        String saved = prefs.getString(KEY_VIDEO, null);
        if (saved == null) {
            videoCard.setVisibility(View.GONE);
            return;
        }
        try {
            videoCard.setVisibility(View.VISIBLE);
            videoCard.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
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
            videoCard.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    videoCard.setVisibility(View.GONE);
                    return true;
                }
            });
            videoCard.setVideoURI(Uri.parse(saved));
        } catch (Exception e) {
            videoCard.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------ default dialer

    private void requestDefaultDialer() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                        Toast.makeText(this, R.string.default_already, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE);
                    return;
                }
            }
            if (Build.VERSION.SDK_INT >= 23) {
                Intent i = new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER);
                i.putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, getPackageName());
                startActivityForResult(i, REQ_ROLE);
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
            prefs.edit().putString(KEY_VIDEO, uri.toString()).apply();
            loadPreview();
        }
    }

    private void loadPreview() {
        String saved = prefs.getString(KEY_VIDEO, null);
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
                    return true; // يمنع نافذة "لا يمكن تشغيل الفيديو"
                }
            });
            videoPreview.setVideoURI(Uri.parse(saved));
            txtVideoName.setText(R.string.video_selected);
        } catch (Exception e) {
            videoPreview.setVisibility(View.GONE);
            txtVideoName.setText(R.string.video_none);
        }
    }

    // ------------------------------------------------------------------ text to speech

    private void setupTts() {
        try {
            tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    if (status == TextToSpeech.SUCCESS) {
                        int r = tts.setLanguage(new Locale("ar"));
                        ttsReady = (r != TextToSpeech.LANG_MISSING_DATA
                                && r != TextToSpeech.LANG_NOT_SUPPORTED);
                        if (!ttsReady) {
                            // نرجع للغة الجهاز بدل الفشل
                            int r2 = tts.setLanguage(Locale.getDefault());
                            ttsReady = (r2 != TextToSpeech.LANG_MISSING_DATA
                                    && r2 != TextToSpeech.LANG_NOT_SUPPORTED);
                        }
                    }
                }
            });
        } catch (Exception e) {
            ttsReady = false;
        }
    }

    private void speak(String text, boolean showErrors) {
        if (tts == null || !ttsReady) {
            if (showErrors) Toast.makeText(this, R.string.tts_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dialer_tts");
        } catch (Exception ignored) {
        }
    }
}

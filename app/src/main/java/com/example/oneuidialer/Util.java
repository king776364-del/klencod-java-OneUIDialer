package com.example.oneuidialer;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;

final class Util {

    static final String PREFS = "oneui_dialer_prefs";
    static final String KEY_VIDEO = "bg_video_uri";
    static final String KEY_ANNOUNCE = "announce_caller";
    static final String KEY_AUTO_REC = "auto_record";
    static final String KEY_PROX = "proximity_off";

    private static final int[] AVATAR_COLORS = {
            0xFF7A3B0A, 0xFF0B5D3B, 0xFF0B4F6C, 0xFF5B2A86,
            0xFF8A1C3A, 0xFF1F4E79, 0xFF6B5B00, 0xFF2F5D50
    };

    private Util() {
    }

    static String digitsOnly(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') sb.append(ch);
        }
        return sb.toString();
    }

    /** يقرأ الرقم رقماً رقماً: 0 5 0 1 ... */
    static String spokenNumber(String number) {
        String d = digitsOnly(number);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(d.charAt(i));
        }
        return sb.toString();
    }

    static int colorForName(String name) {
        if (name == null || name.length() == 0) return 0xFF37443D;
        int h = name.hashCode();
        if (h < 0) h = -h;
        if (h < 0) h = 0;
        return AVATAR_COLORS[h % AVATAR_COLORS.length];
    }

    /** اسم جهة الاتصال لهذا الرقم أو "" إن لم توجد */
    static String lookupName(Context ctx, String number) {
        if (number == null || number.length() == 0) return "";
        Cursor c = null;
        try {
            Uri uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            c = ctx.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                return n == null ? "" : n;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "";
    }

    static boolean isDefaultDialer(Context ctx) {
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            return tm != null && ctx.getPackageName().equals(tm.getDefaultDialerPackage());
        } catch (Exception e) {
            return false;
        }
    }
}

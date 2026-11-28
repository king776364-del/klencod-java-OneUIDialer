package com.example.oneuidialer;

import android.content.Context;
import android.net.Uri;
import android.telecom.Call;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** يحتفظ بالمكالمات الحالية ويُعلم الواجهات عند أي تغيير */
final class CallManager {

    interface Listener {
        void onCallsChanged();
    }

    static final List<Call> calls = new ArrayList<Call>();
    private static final List<Listener> listeners = new ArrayList<Listener>();
    private static final Map<Call, String> names = new HashMap<Call, String>();

    static InCallServiceImpl service;

    private CallManager() {
    }

    static void add(Context ctx, Call call) {
        if (!calls.contains(call)) calls.add(call);
        String number = numberOf(call);
        String name = Util.lookupName(ctx, number);
        if (name.length() == 0) {
            try {
                String d = call.getDetails().getCallerDisplayName();
                if (d != null) name = d;
            } catch (Exception ignored) {
            }
        }
        names.put(call, name);
        notifyChanged();
    }

    static void remove(Call call) {
        calls.remove(call);
        names.remove(call);
        notifyChanged();
    }

    @SuppressWarnings("deprecation")
    static Call current() {
        for (int i = 0; i < calls.size(); i++) {
            if (calls.get(i).getState() == Call.STATE_RINGING) return calls.get(i);
        }
        for (int i = 0; i < calls.size(); i++) {
            int s = calls.get(i).getState();
            if (s != Call.STATE_DISCONNECTED && s != Call.STATE_DISCONNECTING) return calls.get(i);
        }
        return calls.isEmpty() ? null : calls.get(calls.size() - 1);
    }

    static String numberOf(Call call) {
        try {
            Uri h = call.getDetails().getHandle();
            if (h != null && h.getSchemeSpecificPart() != null) return h.getSchemeSpecificPart();
        } catch (Exception ignored) {
        }
        return "";
    }

    static String nameOf(Call call) {
        String n = names.get(call);
        return n == null ? "" : n;
    }

    static void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    static void removeListener(Listener l) {
        listeners.remove(l);
    }

    static void notifyChanged() {
        List<Listener> copy = new ArrayList<Listener>(listeners);
        for (int i = 0; i < copy.size(); i++) {
            try {
                copy.get(i).onCallsChanged();
            } catch (Exception ignored) {
            }
        }
    }
}

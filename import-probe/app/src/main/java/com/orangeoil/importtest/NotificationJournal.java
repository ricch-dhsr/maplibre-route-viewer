package com.orangeoil.importtest;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class NotificationJournal {
    private static final String PREF = "notification_probe";
    private static final int MAX_CHARS = 36000;
    static volatile boolean connected = false;
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static synchronized void setEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean("enabled",value).apply();
    }
    static synchronized void clear(Context c) {
        prefs(c).edit().remove("log").apply();
    }
    static synchronized String get(Context c) {
        return prefs(c).getString("log","");
    }
    static synchronized void append(Context c, String entry) {
        if (!enabled(c)) return;
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        String log = get(c) + "\n--- " + stamp + " ---\n" + entry + "\n";
        while (log.length() > MAX_CHARS) {
            int cut = log.indexOf("\n--- ",1);
            if(cut < 0) { log = log.substring(log.length()-MAX_CHARS); break; }
            log = log.substring(cut);
        }
        prefs(c).edit().putString("log",log).apply();
    }
}

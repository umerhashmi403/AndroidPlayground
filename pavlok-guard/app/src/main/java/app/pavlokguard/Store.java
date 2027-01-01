package app.pavlokguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONException;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Saved settings and state, the two passwords, and the log. Every write is synchronous, so a kill can't undo it. */
final class Store {
    static final String TAG = "PavlokGuard";
    /** App blocking can't be loosened before this time, even though the timed lock it came from is over. */
    static final String APPS_HELD = "appsHeldUntil";
    private static final int LOG_CHARS = 60_000;

    private static Store instance;
    private final SharedPreferences prefs;
    private Cfg cfg;
    final PasswordLock pavlok, apps;

    static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        prefs = c.getSharedPreferences("guard", Context.MODE_PRIVATE);
        pavlok = new PasswordLock(this, prefs, "", "Pavlok");
        apps = new PasswordLock(this, prefs, "apps-", "App blocking");
        try {
            cfg = Cfg.fromJson(prefs.getString("cfg", "{}"));
        } catch (JSONException e) {
            Log.e(TAG, "settings unreadable", e);
            cfg = new Cfg();
        }
    }

    // ---- settings ----

    synchronized Cfg cfg() { return cfg; }

    synchronized void save() { prefs.edit().putString("cfg", cfg.toJson()).commit(); }

    // ---- simple state ----

    long num(String k) { return prefs.getLong(k, 0); }
    void num(String k, long v) { prefs.edit().putLong(k, v).commit(); }

    Set<String> set(String k) { return new LinkedHashSet<>(prefs.getStringSet(k, Collections.emptySet())); }
    void set(String k, Set<String> v) { if (!v.equals(set(k))) prefs.edit().putStringSet(k, v).commit(); }

    // ---- who may change things ----

    /** Nothing about beeping or the phone lock can be loosened while this is true. */
    boolean locked(long now) { return cfg().lockActive(now) || pavlok.shut(now); }

    /**
     * No app can be allowed and nothing installed while this is true. App blocking has its own password; until one is
     * set, the Pavlok password covers it.
     */
    boolean appsLocked(long now) {
        return cfg().lockActive(now) || now < num(APPS_HELD) || (apps.isSet() ? apps.shut(now) : pavlok.shut(now));
    }

    /**
     * Keeps app blocking as locked as it was when the rest is released: a timed lock still counts for it until its
     * planned end, and it takes over the Pavlok password if it had none of its own.
     */
    void holdApps(long now) {
        if (cfg().lockActive(now)) num(APPS_HELD, Math.max(num(APPS_HELD), cfg().lockEnd));
        if (!apps.isSet() && pavlok.isSet()) {
            pavlok.copyTo(apps);
            log("App blocking keeps the old Pavlok password");
        }
    }

    void tidy(long now) {
        pavlok.tidy(now);
        apps.tidy(now);
        if (num("installUntil") != 0 && (now >= num("installUntil") || now < num("installFrom"))) num("installUntil", 0);
    }

    // ---- log ----

    synchronized void log(String s) {
        Log.i(TAG, s);
        String line = new SimpleDateFormat("EEE d MMM HH:mm:ss", Locale.getDefault()).format(new Date()) + "  " + s;
        String all = line + "\n" + prefs.getString("log", "");
        prefs.edit().putString("log", all.length() > LOG_CHARS ? all.substring(0, LOG_CHARS) : all).apply();
    }

    String log() { return prefs.getString("log", ""); }
}

package app.pavlokguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import org.json.JSONException;

import java.security.GeneralSecurityException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Saved settings and state, the admin password, and the log. Every write is synchronous, so a kill can't undo it. */
final class Store {
    static final String TAG = "PavlokGuard";
    static final long UNLOCK_MS = 10 * 60_000L;
    private static final int FREE_ATTEMPTS = 5;
    private static final int LOG_CHARS = 60_000;

    private static Store instance;
    private final SharedPreferences prefs;
    private Cfg cfg;

    static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        prefs = c.getSharedPreferences("guard", Context.MODE_PRIVATE);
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

    boolean hasPassword() { return prefs.contains("pwHash"); }

    /** Nothing can be loosened while this is true. */
    boolean locked(long now) {
        if (cfg().lockActive(now)) return true;
        return hasPassword() && !(num("unlockFrom") <= now && now < num("unlockUntil"));
    }

    void setPassword(char[] pw) throws GeneralSecurityException {
        byte[] salt = PasswordHasher.newSalt();
        int it = PasswordHasher.calibrate();
        byte[] h = PasswordHasher.hash(pw, salt, it);
        prefs.edit().putString("pwSalt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("pwHash", Base64.encodeToString(h, Base64.NO_WRAP)).putInt("pwIter", it)
                .putLong("fails", 0).putLong("triesFrom", 0).commit();
    }

    void clearPassword() {
        prefs.edit().remove("pwSalt").remove("pwHash").remove("pwIter").putLong("fails", 0)
                .putLong("triesFrom", 0).commit();
    }

    /** Null when the password is right, otherwise what to tell the user. Wrong tries get slower. */
    synchronized String checkPassword(char[] pw, long now) {
        long from = num("triesFrom");
        if (now < from) return "Too many wrong tries. Try again in " + ((from - now) / 60_000 + 1) + " min.";
        boolean ok;
        try {
            ok = PasswordHasher.matches(pw, Base64.decode(prefs.getString("pwSalt", ""), Base64.NO_WRAP),
                    prefs.getInt("pwIter", PasswordHasher.MIN_ITERATIONS),
                    Base64.decode(prefs.getString("pwHash", ""), Base64.NO_WRAP));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return "Couldn't check the password.";
        }
        if (ok) {
            prefs.edit().putLong("fails", 0).putLong("triesFrom", 0).commit();
            return null;
        }
        long fails = num("fails") + 1;
        long wait = fails < FREE_ATTEMPTS ? 0 : Math.min(60, 1L << Math.min(6, fails - FREE_ATTEMPTS)) * 60_000L;
        prefs.edit().putLong("fails", fails).putLong("triesFrom", now + wait).commit();
        log("Wrong password (" + fails + " in a row)");
        return "Wrong password.";
    }

    void unlock(long now) {
        prefs.edit().putLong("unlockFrom", now).putLong("unlockUntil", now + UNLOCK_MS).commit();
        log("Unlocked for 10 minutes");
    }

    void relock() { num("unlockUntil", 0); }

    // ---- log ----

    synchronized void log(String s) {
        Log.i(TAG, s);
        String line = new SimpleDateFormat("EEE d MMM HH:mm:ss", Locale.getDefault()).format(new Date()) + "  " + s;
        String all = line + "\n" + prefs.getString("log", "");
        prefs.edit().putString("log", all.length() > LOG_CHARS ? all.substring(0, LOG_CHARS) : all).apply();
    }

    String log() { return prefs.getString("log", ""); }
}

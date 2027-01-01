package app.pavlokguard;

import android.content.SharedPreferences;
import android.util.Base64;

import java.security.GeneralSecurityException;

/** One password and the 10 minutes it unlocks for. There are two: for the Pavlok side, and for app blocking. */
final class PasswordLock {
    static final long UNLOCK_MS = 10 * 60_000L;
    private static final int FREE_ATTEMPTS = 5;

    final String name;
    private final String prefix;
    private final SharedPreferences prefs;
    private final Store store;

    PasswordLock(Store store, SharedPreferences prefs, String prefix, String name) {
        this.store = store;
        this.prefs = prefs;
        this.prefix = prefix;
        this.name = name;
    }

    boolean isSet() { return prefs.contains(prefix + "pwHash"); }

    /** Set, and not unlocked right now. */
    boolean shut(long now) { return isSet() && !(num("unlockFrom") <= now && now < until()); }

    long until() { return num("unlockUntil"); }

    void set(char[] pw) throws GeneralSecurityException {
        byte[] salt = PasswordHasher.newSalt();
        int it = PasswordHasher.calibrate();
        write(Base64.encodeToString(salt, Base64.NO_WRAP),
                Base64.encodeToString(PasswordHasher.hash(pw, salt, it), Base64.NO_WRAP), it);
        store.log(name + " password set");
    }

    private void write(String salt, String hash, int iterations) {
        prefs.edit().putString(prefix + "pwSalt", salt).putString(prefix + "pwHash", hash)
                .putInt(prefix + "pwIter", iterations).putLong(prefix + "fails", 0).putLong(prefix + "triesFrom", 0)
                .putLong(prefix + "unlockUntil", 0).commit();
    }

    void copyTo(PasswordLock other) {
        other.write(prefs.getString(prefix + "pwSalt", ""), prefs.getString(prefix + "pwHash", ""),
                prefs.getInt(prefix + "pwIter", PasswordHasher.MIN_ITERATIONS));
    }

    void clear() {
        prefs.edit().remove(prefix + "pwSalt").remove(prefix + "pwHash").remove(prefix + "pwIter")
                .putLong(prefix + "fails", 0).putLong(prefix + "triesFrom", 0).putLong(prefix + "unlockUntil", 0).commit();
    }

    boolean matches(char[] pw) throws GeneralSecurityException {
        return isSet() && PasswordHasher.matches(pw, Base64.decode(prefs.getString(prefix + "pwSalt", ""), Base64.NO_WRAP),
                prefs.getInt(prefix + "pwIter", PasswordHasher.MIN_ITERATIONS),
                Base64.decode(prefs.getString(prefix + "pwHash", ""), Base64.NO_WRAP));
    }

    /** Null when the password is right, otherwise what to tell the user. Wrong tries get slower. */
    synchronized String check(char[] pw, long now) {
        long from = num("triesFrom");
        if (now < from) return "Too many wrong tries. Try again in " + ((from - now) / 60_000 + 1) + " min.";
        try {
            if (matches(pw)) {
                prefs.edit().putLong(prefix + "fails", 0).putLong(prefix + "triesFrom", 0).commit();
                return null;
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return "Couldn't check the password.";
        }
        long fails = num("fails") + 1;
        long wait = fails < FREE_ATTEMPTS ? 0 : Math.min(60, 1L << Math.min(6, fails - FREE_ATTEMPTS)) * 60_000L;
        prefs.edit().putLong(prefix + "fails", fails).putLong(prefix + "triesFrom", now + wait).commit();
        store.log("Wrong " + name + " password (" + fails + " in a row)");
        return "Wrong password.";
    }

    void unlock(long now) {
        prefs.edit().putLong(prefix + "unlockFrom", now).putLong(prefix + "unlockUntil", now + UNLOCK_MS).commit();
        store.log(name + " unlocked for 10 minutes");
    }

    void relock() { prefs.edit().putLong(prefix + "unlockUntil", 0).commit(); }

    /** Forgets an unlock that has run out, so setting the clock back can't revive it. */
    void tidy(long now) {
        if (until() != 0 && (now >= until() || now < num("unlockFrom"))) relock();
    }

    private long num(String k) { return prefs.getLong(prefix + k, 0); }
}

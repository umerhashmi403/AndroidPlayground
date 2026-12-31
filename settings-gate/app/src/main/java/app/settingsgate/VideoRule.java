package app.settingsgate;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Video blocking (2.14): keeps the current {@link VideoPlan} and the apps closed for playing video.
 * {@link VideoWatch} does the noticing; {@link GuardService} closes the apps named here.
 */
final class VideoRule {
    static final String K_PLAN = "video_plan";
    static final String K_CLOCK = "video_clock";
    private static final String K_CLOSED = "video_closed";       // "package until" lines
    private static final String K_STATE = "video_state";         // last state written to the log
    static final String K_SUSPENDED = "video_suspended";         // paused for a moment to end a floating video

    private static final long CLOCK_EVERY_MS = 30_000;
    private static final long EXCLUDED_EVERY_MS = 60_000;

    /** Never covered: a moving map with music playing looks like a video, and closing it ends navigation. */
    private static final Set<String> MAPS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.maps", "com.google.android.apps.mapslite", "com.waze",
            "com.here.app.maps", "com.sygic.aura", "net.osmand", "net.osmand.plus", "com.citymapper.app.release",
            "com.google.android.projection.gearhead"));
    private static final Set<String> SYSTEM = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"));

    private static VideoPlan plan;
    private static SteadyClock clock, savedClock;
    private static final Map<String, Long> closed = new LinkedHashMap<>();
    private static volatile Set<String> closedNow = Collections.emptySet();
    private static volatile boolean running;
    private static Set<String> excluded = Collections.emptySet();
    private static long excludedAt;
    private static long floatingAt;

    private VideoRule() {}

    // ---- time --------------------------------------------------------------------------------

    private static int bootCount(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
    }

    /** The timer's own clock (see SteadyClock); written down every 30 s and after any jump. */
    static synchronized long now(Context c) {
        load(c);
        clock = SteadyClock.next(clock, System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(c));
        if (plan.end > 0 && (clock.jumpedSince(savedClock) || clock.steady - savedClock.steady >= CLOCK_EVERY_MS)) {
            saveClock(c);
        }
        return clock.steady;
    }

    private static void saveClock(Context c) {
        savedClock = clock;
        Gate.prefs(c).edit().putString(K_CLOCK, clock.store()).commit();
    }

    private static void load(Context c) {
        if (plan != null) return;
        SharedPreferences p = Gate.prefs(c);
        plan = VideoPlan.load(p.getString(K_PLAN, ""));
        clock = savedClock = plan.end > 0 ? SteadyClock.load(p.getString(K_CLOCK, null)) : null;
        for (String line : p.getString(K_CLOSED, "").split("\n")) {
            String[] parts = line.split(" ");
            if (parts.length != 2) continue;
            try {
                closed.put(parts[0], Long.parseLong(parts[1]));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /** A time on the timer's clock as a wall-clock time to show. */
    static synchronized String when(Context c, long steady) {
        long wall = System.currentTimeMillis() + (steady - now(c));
        return DateUtils.formatDateTime(c, wall, DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL);
    }

    // ---- the plan ------------------------------------------------------------------------------

    static synchronized VideoPlan plan(Context c) {
        load(c);
        return plan;
    }

    static synchronized VideoPlan.State state(Context c) {
        return plan(c).state(now(c));
    }

    /**
     * Saves a plan. Without the password it can only make a waiting or running one stricter; the
     * parts that would loosen it are returned and left as they were.
     */
    static List<String> save(Context c, VideoPlan wanted, boolean admin) {
        List<String> refused;
        synchronized (VideoRule.class) {
            long now = now(c);
            VideoPlan old = plan;
            boolean fresh = old.state(now) == VideoPlan.State.NONE;
            refused = admin ? new ArrayList<>() : VideoPlan.loosened(old, wanted, now);
            plan = admin ? wanted : VideoPlan.tightened(old, wanted, now);
            Gate.prefs(c).edit().putString(K_PLAN, plan.store()).commit();
            saveClock(c);
            BlockerLog.add(c, (fresh ? "Video blocking planned: " : "Video blocking changed: ")
                    + describe(c, plan) + (admin ? " (password)" : "")
                    + (refused.isEmpty() ? "" : "; needs the password: " + String.join(", ", refused)));
        }
        tick(c);
        return refused;
    }

    /**
     * An imported plan (its times on the timer's clock) as it's stored: the plan, and the clock it runs on
     * (null for one without times, which is only what the next plan starts out with). The import
     * writes both together with everything else, then calls {@link #reload}.
     */
    static synchronized String[] forImport(Context c, VideoPlan p) {
        now(c);
        return new String[] {p.store(), p.end > p.start ? clock.store() : null};
    }

    /** What's stored was replaced by an import. */
    static void reload(Context c) {
        synchronized (VideoRule.class) {
            plan = null;
            clock = savedClock = null;
            closed.clear();
            VideoPlan p = plan(c);
            BlockerLog.add(c, p.end > p.start ? "Video blocking set by the import: " + describe(c, p)
                    : "Video blocking: the import set what the next plan starts out with");
        }
        tick(c);
    }

    /** Ends it at once (password holder only; the caller has checked). */
    static void cancel(Context c) {
        synchronized (VideoRule.class) {
            VideoPlan old = plan(c);
            plan = new VideoPlan(0, 0, old.allowedS, old.closedMin, old.every, old.apps);
            Gate.prefs(c).edit().putString(K_PLAN, plan.store()).remove(K_CLOCK).putString(K_STATE, "").commit();
            clock = savedClock = null;
            BlockerLog.add(c, "Video blocking cancelled (password)");
        }
        tick(c);
    }

    static String describe(Context c, VideoPlan p) {
        List<String> names = new ArrayList<>();
        for (String a : p.apps) names.add(Limits.label(c, a));
        return when(c, p.start) + " to " + when(c, p.end) + ", "
                + (p.every ? "every app" : names.isEmpty() ? "no apps" : String.join(", ", names))
                + ", " + p.allowedS + " s of video, then closed for " + p.closedMin + " min";
    }

    /** From the watchdog every few seconds: starts, ends, and lets closed apps open again. */
    static void tick(Context c) {
        synchronized (VideoRule.class) {
            boolean ready = Gate.isDeviceOwner(c) && Gate.hasPassword(c);
            long now = now(c);
            VideoPlan.State s = ready ? plan.state(now) : VideoPlan.State.NONE;
            boolean run = s == VideoPlan.State.RUNNING;
            boolean changed = false;
            for (String p : new ArrayList<>(closed.keySet())) {
                if (!run || closed.get(p) <= now) {
                    closed.remove(p);
                    changed = true;
                }
            }
            if (changed) saveClosed(c);
            closedNow = closed.isEmpty() ? Collections.emptySet() : new HashSet<>(closed.keySet());
            running = run;
            SharedPreferences p = Gate.prefs(c);
            if (plan.end > 0 && !s.name().equals(p.getString(K_STATE, ""))) {
                p.edit().putString(K_STATE, s.name()).commit();
                if (run) BlockerLog.add(c, "Video blocking started, until " + when(c, plan.end));
                else if (s == VideoPlan.State.NONE && ready) BlockerLog.add(c, "Video blocking ended");
            }
            if (s == VideoPlan.State.NONE && ready && plan.end > 0) {
                // Over: keep the settings for next time, drop the times.
                plan = new VideoPlan(0, 0, plan.allowedS, plan.closedMin, plan.every, plan.apps);
                p.edit().putString(K_PLAN, plan.store()).remove(K_CLOCK).putString(K_STATE, "").commit();
                clock = savedClock = null;
            }
        }
        releaseFloating(c);
    }

    // ---- which apps ----------------------------------------------------------------------------

    static boolean running() {
        return running;
    }

    static boolean isMap(Context c, String pkg) {
        return MAPS.contains(pkg) || category(c, pkg) == ApplicationInfo.CATEGORY_MAPS;
    }

    private static int category(Context c, String pkg) {
        try {
            return c.getPackageManager().getApplicationInfo(pkg, 0).category;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return ApplicationInfo.CATEGORY_UNDEFINED;
        }
    }

    /** Apps that can be ticked: those with an icon, plus the photo and Files pickers (both play videos). */
    static List<String> candidates(Context c) {
        Set<String> out = new LinkedHashSet<>(Limits.limitableApps(c));
        out.addAll(Pickers.installedPickers(c));
        out.removeAll(Limits.notLimitable(c));
        out.removeAll(SYSTEM);
        out.removeIf(p -> isMap(c, p));
        return new ArrayList<>(out);
    }

    /** True while video blocking runs and covers this app. */
    static boolean covers(Context c, String pkg) {
        if (!running || SYSTEM.contains(pkg) || pkg.equals(c.getPackageName())) return false;
        VideoPlan p = plan(c);
        if (!p.every && !p.apps.contains(pkg)) return false;
        long t = SystemClock.elapsedRealtime();
        synchronized (VideoRule.class) {
            if (excludedAt == 0 || t - excludedAt > EXCLUDED_EVERY_MS) {
                excluded = Limits.notLimitable(c);
                excludedAt = t;
            }
            if (excluded.contains(pkg)) return false;
        }
        if (isMap(c, pkg)) return false;
        // "Every app" leaves games out: moving picture and sound are what a game is. Tick one to cover it.
        return p.apps.contains(pkg) || category(c, pkg) != ApplicationInfo.CATEGORY_GAME;
    }

    // ---- closing -------------------------------------------------------------------------------

    /** Read on every window event by the watchdog, so kept in memory. */
    static boolean isClosed(String pkg) {
        return closedNow.contains(pkg);
    }

    /**
     * Closed, and to be kept off the screen now. Not while the phone is ringing or in a call (2.14.1),
     * so an app closed for a video can still show its call screen; it's closed again afterwards.
     */
    static boolean keepClosed(Context c, String pkg) {
        if (!isClosed(pkg)) return false;
        AudioManager am = c.getSystemService(AudioManager.class);
        int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        return mode != AudioManager.MODE_RINGTONE && mode != AudioManager.MODE_IN_CALL
                && mode != AudioManager.MODE_IN_COMMUNICATION;
    }

    /** {@code pkg} has played its allowed video: closed from now on, for as long as the plan says. */
    static synchronized void close(Context c, String pkg, long watchedMs) {
        long now = now(c);
        if (plan.state(now) != VideoPlan.State.RUNNING) return;
        // At least long enough to get it off the screen, never past the end.
        long until = Math.min(plan.end, now + Math.max(8_000, plan.closedMin * VideoPlan.MINUTE));
        closed.put(pkg, until);
        saveClosed(c);
        closedNow = new HashSet<>(closed.keySet());
        BlockerLog.add(c, Limits.label(c, pkg) + ": video for " + watchedMs / 1000 + " s, closed until " + when(c, until));
    }

    private static void saveClosed(Context c) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Long> e : closed.entrySet()) {
            if (b.length() > 0) b.append('\n');
            b.append(e.getKey()).append(' ').append(e.getValue());
        }
        Gate.prefs(c).edit().putString(K_CLOSED, b.toString()).commit();
    }

    static synchronized String closedMessage(Context c, String pkg) {
        Long until = closed.get(pkg);
        long wall = until == null ? 0 : System.currentTimeMillis() + (until - now(c));
        return Limits.label(c, pkg) + " played a video: closed"
                + (until == null || plan.closedMin == 0 ? "" : " until " + DateUtils.formatDateTime(c, wall, DateUtils.FORMAT_SHOW_TIME));
    }

    /**
     * A floating (picture-in-picture) window ignores Back and Home. Pausing the app ends its
     * window; {@link #releaseFloating} lifts the pause a moment later, so notifications come back.
     */
    static void endFloating(Context c, String pkg) {
        synchronized (Gate.class) {
            floatingAt = SystemClock.elapsedRealtime();
            Set<String> ours = Gate.getSet(c, K_SUSPENDED);
            if (ours.contains(pkg) || Gate.heldByOthers(c, K_SUSPENDED).contains(pkg)) return;
            ours.add(pkg);
            Gate.putSet(c, K_SUSPENDED, ours);
            try {
                String[] failed = Gate.dpm(c).setPackagesSuspended(Gate.admin(c), new String[] {pkg}, true);
                Log.i(Gate.TAG, "video blocking: ended " + pkg + "'s floating window"
                        + (failed != null && failed.length > 0 ? " (Android refused the pause)" : ""));
            } catch (RuntimeException e) {
                Log.w(Gate.TAG, "video blocking: couldn't pause " + pkg, e);
            }
        }
    }

    static void releaseFloating(Context c) {
        synchronized (Gate.class) {
            Set<String> ours = Gate.getSet(c, K_SUSPENDED);
            if (ours.isEmpty() || SystemClock.elapsedRealtime() - floatingAt < 1500 && floatingAt != 0) return;
            Set<String> free = new LinkedHashSet<>(ours);
            free.removeAll(Gate.heldByOthers(c, K_SUSPENDED));
            DevicePolicyManager dpm = Gate.dpm(c);
            ComponentName admin = Gate.admin(c);
            try {
                if (!free.isEmpty()) {
                    dpm.setPackagesSuspended(admin, free.toArray(new String[0]), false);
                    Gate.noteUnpaused(c, free);
                }
            } catch (RuntimeException e) {
                Log.w(Gate.TAG, "video blocking: couldn't unpause " + free, e);
                return;
            }
            Gate.putSet(c, K_SUSPENDED, Collections.emptySet());
        }
    }

    /** For the report. */
    static synchronized String report(Context c) {
        VideoPlan p = plan(c);
        VideoPlan.State s = state(c);
        StringBuilder b = new StringBuilder(s.name().toLowerCase(java.util.Locale.US));
        if (s != VideoPlan.State.NONE) b.append("; ").append(describe(c, p));
        for (Map.Entry<String, Long> e : closed.entrySet()) {
            b.append("; ").append(e.getKey()).append(" closed until ").append(when(c, e.getValue()));
        }
        return b.toString();
    }
}

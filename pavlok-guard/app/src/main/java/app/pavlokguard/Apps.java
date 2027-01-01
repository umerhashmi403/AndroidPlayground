package app.pavlokguard;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.telecom.TelecomManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Blocks every app that isn't essential, and all installing, whether or not the phone is locked. Blocked apps are
 * hidden: they stop, disappear from the home screen and can't be opened, but keep their data. An app Android won't
 * hide is paused instead.
 *
 * Nothing here trusts its own memory of what's blocked. Android takes several seconds to write such a change down,
 * so a restart can undo it; each look compares what Android says now with what the settings ask for.
 */
final class Apps {
    static final long INSTALL_MS = 10 * 60_000L;
    private static final long LOOK_AGAIN_MS = 60_000;
    private static final String PAUSED = "pausedApps";

    /** On for as long as app blocking is. */
    private static final String[] RULES = {UserManager.DISALLOW_ADD_USER, UserManager.DISALLOW_ADD_MANAGED_PROFILE,
            UserManager.DISALLOW_FUN};
    /** On while app blocking is, except while installs are allowed. */
    private static final String[] INSTALL_RULES = {UserManager.DISALLOW_INSTALL_APPS,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY};

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static String last = "";
    private static long lookAt;

    private Apps() {}

    // ---- installs ----

    static boolean installsOpen(Store s, long now) {
        return !s.appsLocked(now) && s.num("installFrom") <= now && now < s.num("installUntil");
    }

    static void openInstalls(Store s, long now) {
        s.num("installFrom", now);
        s.num("installUntil", now + INSTALL_MS);
        s.log("Installing apps allowed for 10 minutes");
    }

    static void closeInstalls(Store s) { s.num("installUntil", 0); }

    // ---- keeping the phone in line ----

    /** Called every few seconds; does the work in the background when something changed, and once a minute anyway. */
    static void sync(Context c, boolean locked) {
        Store s = Store.get(c);
        Cfg g = s.cfg();
        String now = locked + "|" + g.blockApps + "|" + installsOpen(s, System.currentTimeMillis()) + "|" + g.appsAllowed
                + "|" + g.appsRemoved + "|" + g.appsBlocked;
        synchronized (worker) {
            long t = SystemClock.elapsedRealtime();
            if (now.equals(last) && t < lookAt) return;
            last = now;
            lookAt = t + LOOK_AGAIN_MS;
        }
        worker.execute(() -> {
            try {
                apply(c);
            } catch (RuntimeException e) {
                s.log("App blocking: " + e);
            }
        });
    }

    /** Makes the next {@link #sync} look, because an app was added or changed. */
    static void lookAgain() { synchronized (worker) { lookAt = 0; } }

    static synchronized void apply(Context c) {
        if (!Guard.owner(c)) return;
        Store s = Store.get(c);
        Cfg g = s.cfg();
        long now = System.currentTimeMillis();
        boolean block = g.blockApps, open = installsOpen(s, now), locked = s.locked(now);
        DevicePolicyManager d = Guard.dpm(c);
        ComponentName a = Guard.admin(c);
        Bundle have = d.getUserRestrictions(a);
        for (String r : RULES) rule(s, d, a, have, r, block || locked);
        for (String r : INSTALL_RULES) rule(s, d, a, have, r, (locked || block) && !open);

        Set<String> keep = keep(c), allowed = allowed(c), paused = new LinkedHashSet<>(s.set(PAUSED));
        List<String> off = new ArrayList<>(), on = new ArrayList<>(), pause = new ArrayList<>(), resume = new ArrayList<>();
        for (AppRules.Info x : installed(c)) {
            boolean want = block && AppRules.blockNow(x, keep, g.appsBlocked, allowed, open);
            try {
                boolean hidden = d.isApplicationHidden(a, x.pkg);
                if (want && !hidden) {
                    if (d.setApplicationHidden(a, x.pkg, true)) off.add(x.pkg);
                    else pause.add(x.pkg);
                } else if (!want && hidden && d.setApplicationHidden(a, x.pkg, false)) {
                    on.add(x.pkg);
                }
            } catch (RuntimeException e) {
                if (want) pause.add(x.pkg);
            }
            if (!want && paused.contains(x.pkg)) resume.add(x.pkg);
        }
        if (!pause.isEmpty()) {
            Set<String> refused = suspend(s, d, a, pause, true);
            for (String p : pause) if (!refused.contains(p) && paused.add(p)) off.add(p);
            refused.removeAll(s.set("refusedApps"));
            if (!refused.isEmpty()) {
                s.log("Android won't block " + refused);
                refused.addAll(s.set("refusedApps"));
                s.set("refusedApps", refused);
            }
        }
        if (!resume.isEmpty()) {
            resume.removeAll(suspend(s, d, a, resume, false));
            paused.removeAll(resume);
            on.addAll(resume);
        }
        s.set(PAUSED, paused);
        if (!off.isEmpty()) s.log("Blocked " + count(off) + ": " + String.join(", ", off));
        if (!on.isEmpty()) s.log("Unblocked " + count(on) + ": " + String.join(", ", on));
        Guard.updateKiosk(c);
    }

    private static String count(List<String> l) { return l.size() + (l.size() == 1 ? " app" : " apps"); }

    private static void rule(Store s, DevicePolicyManager d, ComponentName a, Bundle have, String r, boolean want) {
        try {
            if (want && !have.getBoolean(r)) d.addUserRestriction(a, r);
            if (!want && have.getBoolean(r)) d.clearUserRestriction(a, r);
        } catch (RuntimeException e) {
            s.log("Android refused \"" + r + "\": " + e.getMessage());
        }
    }

    /** Returns the apps Android refused to pause or resume. */
    private static Set<String> suspend(Store s, DevicePolicyManager d, ComponentName a, List<String> pkgs, boolean on) {
        Set<String> refused = new LinkedHashSet<>();
        try {
            Collections.addAll(refused, d.setPackagesSuspended(a, pkgs.toArray(new String[0]), on));
        } catch (RuntimeException e) {
            s.log("Android refused to pause apps: " + e.getMessage());
            refused.addAll(pkgs);
        }
        return refused;
    }

    // ---- which apps ----

    /** Every app on the phone, hidden ones included. */
    private static List<AppRules.Info> installed(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> icons = answering(pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
        Set<String> media = answering(pm, new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE));
        for (String type : new String[] {"video/mp4", "audio/mpeg", "image/jpeg"}) {
            media.addAll(answering(pm, new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://media/1"), type)));
        }
        media.addAll(answering(pm, new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)));
        List<AppRules.Info> out = new ArrayList<>();
        for (ApplicationInfo i : pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
            if ((i.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
            out.add(new AppRules.Info(i.packageName, system(i), i.uid % 100_000, icons.contains(i.packageName),
                    media.contains(i.packageName)));
        }
        return out;
    }

    private static boolean system(ApplicationInfo i) { return (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0; }

    private static Set<String> answering(PackageManager pm, Intent i) {
        Set<String> out = new LinkedHashSet<>();
        for (ResolveInfo r : pm.queryIntentActivities(i, PackageManager.MATCH_ALL | PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
            out.add(r.activityInfo.packageName);
        }
        return out;
    }

    /** What the phone can't do without: only apps that came with it, so installing a lookalike gets nowhere. */
    private static Set<String> keep(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> k = answering(pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        k.addAll(answering(pm, new Intent(Guard.EMERGENCY_DIAL)));
        for (ResolveInfo r : pm.queryIntentServices(new Intent("android.view.InputMethod"), PackageManager.MATCH_ALL)) {
            k.add(r.serviceInfo.packageName);
        }
        String a11y = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (a11y != null) for (String s : a11y.split(":")) k.add(s.split("/")[0]);
        k.add(phone(c));
        k.removeIf(p -> !cameWithPhone(pm, p));
        k.add(c.getPackageName());
        return k;
    }

    private static boolean cameWithPhone(PackageManager pm, String p) {
        try {
            return p != null && system(pm.getApplicationInfo(p, PackageManager.MATCH_UNINSTALLED_PACKAGES));
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The phone app that came with the phone. Never blocked. */
    static String phone(Context c) { return c.getSystemService(TelecomManager.class).getSystemDialerPackage(); }

    /** Contacts, clock and calculator, under whatever name this phone has them. */
    private static Set<String> standard(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> out = answering(pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS));
        out.addAll(answering(pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)));
        out.addAll(answering(pm, new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        Collections.addAll(out, "com.samsung.android.app.contacts", "com.samsung.android.contacts",
                "com.sec.android.app.clockpackage", "com.sec.android.app.popupcalculator");
        out.removeIf(p -> !cameWithPhone(pm, p));
        return out;
    }

    static Set<String> allowed(Context c) {
        Cfg g = Store.get(c).cfg();
        return AppRules.allowed(standard(c), g.appsAllowed, g.appsRemoved);
    }

    /** Allows or blocks an app. Kept as differences from the standard list. */
    static void allow(Cfg g, String pkg, boolean yes) {
        g.appsAllowed.remove(pkg);
        g.appsRemoved.remove(pkg);
        if (yes) g.appsBlocked.remove(pkg);
        (yes ? g.appsAllowed : g.appsRemoved).add(pkg);
    }

    /** Names of the apps that are blocked, or of those that could be, by package and sorted by name. */
    static Map<String, String> list(Context c, boolean blocked) {
        List<String> extra = Store.get(c).cfg().appsBlocked;
        Set<String> allowed = allowed(c);
        PackageManager pm = c.getPackageManager();
        Set<String> keep = keep(c);
        TreeSet<String[]> sorted = new TreeSet<>((x, y) -> {
            int n = x[1].compareToIgnoreCase(y[1]);
            return n != 0 ? n : x[0].compareTo(y[0]);
        });
        for (AppRules.Info i : installed(c)) {
            if (!AppRules.blockable(i, keep, extra) || !i.icon && i.system && !extra.contains(i.pkg)) continue;
            if (allowed.contains(i.pkg) != blocked) sorted.add(new String[] {i.pkg, label(pm, i.pkg)});
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String[] x : sorted) out.put(x[0], x[1]);
        return out;
    }

    /** Adds an app without an icon to the blocked ones. Null when that's fine, otherwise why not. */
    static String blockByPackage(Context c, String pkg) {
        for (AppRules.Info i : installed(c)) {
            if (!i.pkg.equalsIgnoreCase(pkg)) continue;
            if (AppRules.vital(i, keep(c))) return "The phone can't do without that one.";
            Cfg g = Store.get(c).cfg();
            allow(g, i.pkg, false);
            if (!g.appsBlocked.contains(i.pkg)) g.appsBlocked.add(i.pkg);
            return null;
        }
        return "There's no app with that package name on the phone. New apps are blocked by themselves.";
    }

    static String label(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES).loadLabel(pm).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}

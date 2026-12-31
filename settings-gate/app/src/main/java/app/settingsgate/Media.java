package app.settingsgate;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Photos and videos blocked (2.12). For each app on the list Settings Gate denies the photo and
 * video permissions by device-owner policy, so Settings shows them greyed out and nobody can allow
 * them again there. Anyone can add an app; taking one off needs the password (Admin options).
 * Protected apps can't be listed: their permissions are locked on instead.
 *
 * What it doesn't cover: Android's photo picker needs no permission, so a listed app can still
 * open it and get the photos the user picks there. An app holding All files access could read
 * everything anyway, so a listed app is paused while it has it.
 */
final class Media {
    static final String K_APPS = "media_blocked";
    /** Apps whose permissions Settings Gate has set to denied, so they can be released later. */
    static final String K_DENIED = "media_denied";
    /** Listed apps paused because they have All files access. */
    static final String K_SUSPENDED = "media_suspended";

    /** Photos and videos: Android 13+, Android 14's "selected photos", and the older storage pair. */
    static final List<String> PERMS = Collections.unmodifiableList(Arrays.asList(
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE));

    private static final String OP_ALL_FILES = "android:manage_external_storage";
    /** adb's shell can grant past a policy (the phone has adb off), so look again every 15 s. */
    private static final long CHECK_EVERY_MS = 15_000;
    private static long lastCheck;

    private Media() {}

    static List<String> apps(Context c) {
        return new ArrayList<>(Gate.getSet(c, K_APPS));
    }

    /**
     * Saves the list. Without the password apps can only be added. Returns the apps that stay
     * listed because taking them off needs the password.
     */
    static List<String> setApps(Context c, Set<String> wanted, boolean admin) {
        List<String> kept = new ArrayList<>();
        synchronized (Gate.class) {
            Set<String> before = Gate.getSet(c, K_APPS);
            Set<String> now = new LinkedHashSet<>(wanted);
            if (!admin) {
                for (String p : before) {
                    if (!now.contains(p)) {
                        now.add(p);
                        kept.add(p);
                    }
                }
            }
            now.removeAll(Gate.protectedPackages(c));
            Gate.putSet(c, K_APPS, now);
            for (String p : now) {
                if (!before.contains(p)) BlockerLog.add(c, Limits.label(c, p) + ": photos and videos blocked");
            }
            for (String p : before) {
                if (!now.contains(p)) BlockerLog.add(c, Limits.label(c, p) + ": photos and videos allowed again (password)");
            }
        }
        Gate.enforce(c);
        return kept;
    }

    /** Apps that ask for any of the photo and video permissions, for the list screen. */
    static List<String> candidates(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> launchable = new LinkedHashSet<>();
        try {
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(main, PackageManager.MATCH_ALL)) {
                launchable.add(ri.activityInfo.packageName);
            }
        } catch (RuntimeException e) {
            Log.w(Gate.TAG, "photos and videos: couldn't list apps", e);
        }
        List<String> protectedApps = Gate.protectedPackages(c);
        List<String> out = new ArrayList<>();
        for (String p : launchable) {
            if (p.equals(c.getPackageName()) || protectedApps.contains(p)) continue;
            if (!requested(c, p).isEmpty()) out.add(p);
        }
        return out;
    }

    /** The photo and video permissions {@code pkg} asks for. */
    static List<String> requested(Context c, String pkg) {
        List<String> out = new ArrayList<>();
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions == null) return out;
            for (String perm : pi.requestedPermissions) if (PERMS.contains(perm)) out.add(perm);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
        }
        return out;
    }

    /** Hands every listed app's permissions back (device owner being removed). */
    static void releaseAll(Context c) {
        Gate.putSet(c, K_APPS, new LinkedHashSet<>());
        apply(c);
    }

    /** From the watchdog: a cheap look now and then, for reinstalled or updated apps. */
    static void check(Context c) {
        long t = SystemClock.elapsedRealtime();
        if (lastCheck != 0 && t - lastCheck < CHECK_EVERY_MS) return;
        lastCheck = t;
        apply(c);
    }

    /** Part of every enforce. */
    static void apply(Context c) {
        if (!Gate.isDeviceOwner(c) || !Gate.hasPassword(c)) return;
        DevicePolicyManager dpm = Gate.dpm(c);
        ComponentName admin = Gate.admin(c);
        List<String> protectedApps = Gate.protectedPackages(c);
        PackageManager pm = c.getPackageManager();
        synchronized (Gate.class) {
            Set<String> listed = Gate.getSet(c, K_APPS);
            listed.removeAll(protectedApps);
            Set<String> denied = Gate.getSet(c, K_DENIED);
            Set<String> deniedBefore = new LinkedHashSet<>(denied);
            for (String p : listed) {
                if (!Gate.isInstalled(c, p)) continue;
                for (String perm : requested(c, p)) {
                    // Some versions report "denied" from the policy flag alone, even after adb's shell
                    // granted it past the policy, so the grant itself is checked too.
                    boolean granted = pm.checkPermission(perm, p) == PackageManager.PERMISSION_GRANTED;
                    if (!granted && dpm.getPermissionGrantState(admin, p, perm)
                            == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) continue;
                    Gate.step("deny " + perm + " " + p, () -> {
                        if (!dpm.setPermissionGrantState(admin, p, perm,
                                DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED)) {
                            Log.w(Gate.TAG, "photos and videos: Android refused to deny " + perm + " for " + p);
                        }
                        if (pm.checkPermission(perm, p) == PackageManager.PERMISSION_GRANTED) {
                            // Already "denied" by policy, so Android left the grant alone: clear and set again.
                            dpm.setPermissionGrantState(admin, p, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT);
                            dpm.setPermissionGrantState(admin, p, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED);
                        }
                    });
                }
                denied.add(p);
            }
            // Taken off the list (with the password): the permissions go back to the user's choice.
            // A protected app's permissions are the protection's business, not ours.
            for (String p : new ArrayList<>(denied)) {
                if (listed.contains(p)) continue;
                if (!protectedApps.contains(p) && Gate.isInstalled(c, p)) {
                    for (String perm : requested(c, p)) {
                        // Denied, or granted past the policy by adb's shell: either way still fixed.
                        if (dpm.getPermissionGrantState(admin, p, perm)
                                == DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT) continue;
                        Gate.step("release " + perm + " " + p, () -> dpm.setPermissionGrantState(admin, p, perm,
                                DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT));
                    }
                }
                denied.remove(p);
            }
            if (!denied.equals(deniedBefore)) Gate.putSet(c, K_DENIED, denied);
            pauseAllFiles(c, listed);
        }
    }

    /** True if {@code pkg} has All files access switched on. */
    static boolean hasAllFiles(Context c, String pkg) {
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
            AppOpsManager ops = c.getSystemService(AppOpsManager.class);
            return ops.unsafeCheckOpNoThrow(OP_ALL_FILES, ai.uid, pkg) == AppOpsManager.MODE_ALLOWED;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    /** A listed app with All files access could read every photo, so it stays paused until it's off. */
    private static void pauseAllFiles(Context c, Set<String> listed) {
        DevicePolicyManager dpm = Gate.dpm(c);
        ComponentName admin = Gate.admin(c);
        Set<String> ours = Gate.getSet(c, K_SUSPENDED);
        Set<String> want = new LinkedHashSet<>();
        for (String p : listed) if (Gate.isInstalled(c, p) && hasAllFiles(c, p)) want.add(p);
        Set<String> add = new LinkedHashSet<>();
        for (String p : want) {
            try {
                if (!ours.contains(p) || !dpm.isPackageSuspended(admin, p)) add.add(p);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                add.add(p);
            }
        }
        List<String> refused = new ArrayList<>();
        if (!add.isEmpty()) {
            try {
                String[] failed = dpm.setPackagesSuspended(admin, add.toArray(new String[0]), true);
                if (failed != null) Collections.addAll(refused, failed);
            } catch (RuntimeException e) {
                Log.w(Gate.TAG, "photos and videos: pausing failed", e);
                refused.addAll(add);
            }
            for (String p : add) {
                if (refused.contains(p) || ours.contains(p)) continue;
                BlockerLog.add(c, Limits.label(c, p) + " has All files access, which reads every photo: paused until it's switched off");
            }
        }
        Set<String> release = new LinkedHashSet<>(ours);
        release.removeAll(want);
        release.removeAll(Gate.heldByOthers(c, K_SUSPENDED));
        List<String> unpaused = new ArrayList<>();
        for (String p : release) if (Gate.isInstalled(c, p)) unpaused.add(p);
        if (!unpaused.isEmpty()) {
            try {
                dpm.setPackagesSuspended(admin, unpaused.toArray(new String[0]), false);
                Gate.noteUnpaused(c, unpaused);
                for (String p : unpaused) BlockerLog.add(c, Limits.label(c, p) + ": All files access is off, unpaused");
            } catch (RuntimeException e) {
                Log.w(Gate.TAG, "photos and videos: unpausing failed", e);
            }
        }
        Set<String> now = new LinkedHashSet<>(want);
        now.removeAll(refused);
        if (!now.equals(ours)) Gate.putSet(c, K_SUSPENDED, now);
    }

    /** Apps paused for having All files access. */
    static List<String> paused(Context c) {
        return new ArrayList<>(Gate.getSet(c, K_SUSPENDED));
    }

    /** One line per listed app for the report: each permission's policy state. */
    static List<String> report(Context c) {
        List<String> out = new ArrayList<>();
        DevicePolicyManager dpm = Gate.dpm(c);
        ComponentName admin = Gate.admin(c);
        for (String p : apps(c)) {
            StringBuilder sb = new StringBuilder(p).append(':');
            if (!Gate.isInstalled(c, p)) {
                out.add(sb.append(" not installed").toString());
                continue;
            }
            for (String perm : requested(c, p)) {
                int s;
                try {
                    s = dpm.getPermissionGrantState(admin, p, perm);
                } catch (RuntimeException e) {
                    s = -1;
                }
                int granted = c.getPackageManager().checkPermission(perm, p);
                sb.append(' ').append(perm.substring(perm.lastIndexOf('.') + 1)).append('=')
                        .append(s == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED ? "denied by policy"
                                : s == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED ? "granted by policy"
                                : s == DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT ? "user's choice" : "?")
                        .append(granted == PackageManager.PERMISSION_GRANTED ? " (granted)" : " (not granted)");
            }
            if (hasAllFiles(c, p)) sb.append(" ALL FILES ACCESS ON");
            out.add(sb.toString());
        }
        return out;
    }
}

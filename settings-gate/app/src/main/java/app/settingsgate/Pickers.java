package app.settingsgate;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Photo picker paused while chosen apps are open (2.13). Android's photo picker needs no
 * permission, so an app whose photo access is blocked can still show your photos and play your
 * videos through it. While any listed app has a window on screen (split screen, pop-up view and
 * picture-in-picture included), Settings Gate pauses the photo picker's package, and with the
 * option on the Files picker's too, so asking for a photo shows Android's "app paused" screen.
 * As soon as another app comes forward the pickers are released.
 *
 * Anyone can add an app or switch the Files picker on; undoing either needs the password.
 * The tests found the photo picker in its own package on Android 16 and 17
 * (com.google.android.photopicker) and inside the media storage module on 15; pausing either
 * left media storage working.
 */
final class Pickers {
    static final String K_APPS = "picker_apps";
    static final String K_FILES = "picker_files";
    static final String K_SUSPENDED = "picker_suspended";

    /** Windows that don't count as another app coming forward. */
    private static final Set<String> IGNORED = new HashSet<>(Arrays.asList(
            "android",                       // the "app paused" screen, the chooser
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"));

    private static final long RESOLVE_EVERY_MS = 60_000;
    private static final long VERIFY_EVERY_MS = 15_000;
    private static Set<String> cachedPickers = Collections.emptySet();
    private static long resolvedAt, verifiedAt;
    /** The last decision: true = paused, false = released, null = none yet since start. */
    private static Boolean active;

    private Pickers() {}

    static List<String> apps(Context c) {
        return new ArrayList<>(Gate.getSet(c, K_APPS));
    }

    static boolean filesOn(Context c) {
        return Gate.prefs(c).getBoolean(K_FILES, false);
    }

    /**
     * Saves the list and the Files option. Without the password apps can only be added and the
     * option only switched on. Returns what stayed as it was because undoing it needs the password.
     */
    static List<String> save(Context c, Set<String> wanted, boolean files, boolean admin) {
        List<String> kept = new ArrayList<>();
        synchronized (Gate.class) {
            Set<String> before = Gate.getSet(c, K_APPS);
            Set<String> now = new LinkedHashSet<>(wanted);
            if (!admin) {
                for (String p : before) {
                    if (!now.contains(p)) {
                        now.add(p);
                        kept.add(Limits.label(c, p));
                    }
                }
            }
            now.removeAll(Gate.protectedPackages(c));
            Gate.putSet(c, K_APPS, now);
            boolean filesBefore = filesOn(c);
            boolean filesNow = files;
            if (filesBefore && !files && !admin) {
                filesNow = true;
                kept.add("the Files picker option");
            }
            Gate.prefs(c).edit().putBoolean(K_FILES, filesNow).commit();
            for (String p : now) {
                if (!before.contains(p)) BlockerLog.add(c, Limits.label(c, p) + ": photo picker paused while it's open");
            }
            for (String p : before) {
                if (!now.contains(p)) BlockerLog.add(c, Limits.label(c, p) + ": photo picker allowed again while it's open (password)");
            }
            if (filesNow != filesBefore) {
                BlockerLog.add(c, filesNow ? "The Files picker is paused too while those apps are open"
                        : "The Files picker is no longer paused (password)");
            }
            resolvedAt = 0; // the set of pickers may have changed with the option
        }
        return kept;
    }

    /** The list or the option was changed by an import: look again which pickers there are. */
    static void changed() {
        synchronized (Gate.class) {
            resolvedAt = 0;
        }
    }

    /** The packages that answer a request for a photo, plus the Files picker with the option on. */
    static Set<String> pickerPackages(Context c) {
        long t = SystemClock.elapsedRealtime();
        if (resolvedAt != 0 && t - resolvedAt < RESOLVE_EVERY_MS) return cachedPickers;
        Set<String> out = new LinkedHashSet<>();
        String files = resolve(c, new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE));
        String photo = resolve(c, new Intent("android.provider.action.PICK_IMAGES"));
        String content = resolve(c, new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE));
        if (photo != null) out.add(photo);
        // On 15 and 16 "get content" for images goes straight to the photo picker; on 17 it goes
        // through the Files picker first, which hands on to the (paused) photo picker.
        if (content != null && !content.equals(files)) out.add(content);
        if (filesOn(c) && files != null) out.add(files);
        out.remove(c.getPackageName());
        out.removeAll(IGNORED);
        out.removeAll(Gate.protectedPackages(c));
        cachedPickers = Collections.unmodifiableSet(out);
        resolvedAt = t;
        return cachedPickers;
    }

    /** The photo picker and the Files picker, paused or not (video blocking can cover them, 2.14). */
    static Set<String> installedPickers(Context c) {
        Set<String> out = new LinkedHashSet<>();
        for (Intent i : new Intent[] {new Intent("android.provider.action.PICK_IMAGES"),
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE)}) {
            String p = resolve(c, i);
            if (p != null) out.add(p);
        }
        out.removeAll(IGNORED);
        return out;
    }

    private static String resolve(Context c, Intent i) {
        try {
            ResolveInfo ri = c.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            return ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * From the watchdog on every window change and every few seconds, with the packages that have
     * an app window on screen. Pauses or releases the pickers; returns true when a picker window
     * is showing while it should be paused (it opened before the pause), so it gets closed.
     */
    static boolean onScreen(Context c, List<String> onScreen) {
        boolean ready = Gate.isDeviceOwner(c) && Gate.hasPassword(c);
        Set<String> listed = ready ? Gate.getSet(c, K_APPS) : Collections.emptySet();
        if (!listed.isEmpty()) listed.removeAll(Gate.protectedPackages(c));
        Set<String> pickers = pickerPackages(c);
        if (listed.isEmpty()) {
            if (!Boolean.FALSE.equals(active) || !Gate.getSet(c, K_SUSPENDED).isEmpty()) apply(c, pickers, false);
            return false;
        }
        boolean sawListed = false, sawOther = false, sawPicker = false;
        for (String p : onScreen) {
            if (listed.contains(p)) sawListed = true;
            else if (pickers.contains(p)) sawPicker = true;
            else if (!IGNORED.contains(p)) sawOther = true;
        }
        // Only a picker or a system dialog on screen: keep the last decision.
        Boolean want = sawListed ? Boolean.TRUE : sawOther ? Boolean.FALSE : null;
        long t = SystemClock.elapsedRealtime();
        if (want != null && !want.equals(active)) {
            apply(c, pickers, want);
        } else if (Boolean.TRUE.equals(active) && t - verifiedAt > VERIFY_EVERY_MS) {
            apply(c, pickers, true); // a restart straight after can lose a pause
        }
        return sawPicker && Boolean.TRUE.equals(active);
    }

    private static void apply(Context c, Set<String> pickers, boolean pause) {
        verifiedAt = SystemClock.elapsedRealtime();
        List<String> refused = new ArrayList<>();
        List<String> paused = new ArrayList<>();
        List<String> released = new ArrayList<>();
        synchronized (Gate.class) {
            DevicePolicyManager dpm = Gate.dpm(c);
            ComponentName admin = Gate.admin(c);
            Set<String> ours = Gate.getSet(c, K_SUSPENDED);
            Set<String> want = pause ? new LinkedHashSet<>(pickers) : new LinkedHashSet<>();
            Set<String> add = new LinkedHashSet<>();
            for (String p : want) {
                try {
                    if (!ours.contains(p) || !dpm.isPackageSuspended(admin, p)) add.add(p);
                } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                    add.add(p);
                }
            }
            if (!add.isEmpty()) {
                try {
                    String[] failed = dpm.setPackagesSuspended(admin, add.toArray(new String[0]), true);
                    if (failed != null) Collections.addAll(refused, failed);
                } catch (RuntimeException e) {
                    Log.w(Gate.TAG, "photo picker: pausing failed", e);
                    refused.addAll(add);
                }
                for (String p : add) if (!refused.contains(p)) paused.add(p);
            }
            Set<String> release = new LinkedHashSet<>(ours);
            release.removeAll(want);
            release.removeAll(Gate.heldByOthers(c, K_SUSPENDED));
            List<String> unpause = new ArrayList<>();
            for (String p : release) if (Gate.isInstalled(c, p)) unpause.add(p);
            if (!unpause.isEmpty()) {
                try {
                    dpm.setPackagesSuspended(admin, unpause.toArray(new String[0]), false);
                    Gate.noteUnpaused(c, unpause);
                    released.addAll(unpause);
                } catch (RuntimeException e) {
                    Log.w(Gate.TAG, "photo picker: releasing failed", e);
                }
            }
            Set<String> now = new LinkedHashSet<>(want);
            now.removeAll(refused);
            if (!now.equals(ours)) Gate.putSet(c, K_SUSPENDED, now);
        }
        active = pause;
        if (!paused.isEmpty()) Log.i(Gate.TAG, "photo picker: paused " + paused);
        if (!released.isEmpty()) Log.i(Gate.TAG, "photo picker: released " + released);
        if (!refused.isEmpty()) Log.w(Gate.TAG, "photo picker: Android won't pause " + refused);
    }

    /** For the report. */
    static String state(Context c) {
        return "apps " + apps(c) + "; Files picker too: " + filesOn(c) + "; pickers "
                + pickerPackages(c) + "; paused now: " + Gate.getSet(c, K_SUSPENDED)
                + "; last decision: " + (active == null ? "none yet" : active ? "paused" : "released");
    }
}

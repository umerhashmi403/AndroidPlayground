package app.pavlokguard;

import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.UserManager;
import android.provider.Settings;
import android.telecom.TelecomManager;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * What the phone is and isn't allowed to do while Pavlok Guard is locked. Needs the app to be device owner.
 * {@link Apps} has the rules about apps and installing, which don't wait for a lock.
 */
final class Guard {
    static final String EMERGENCY_DIAL = "com.android.phone.EmergencyDialer.DIAL";
    private static final String SETTINGS_APP = "com.android.settings";

    /** Without these, app blocking could be undone too, so they're also on while only that is locked. */
    private static final String[] SHARED_RULES = {
            UserManager.DISALLOW_FACTORY_RESET, UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_DEBUGGING_FEATURES, UserManager.DISALLOW_CONFIG_DATE_TIME,
    };
    private static final String[] RULES = {
            UserManager.DISALLOW_UNINSTALL_APPS, UserManager.DISALLOW_APPS_CONTROL,
            UserManager.DISALLOW_CONFIG_LOCATION, UserManager.DISALLOW_AIRPLANE_MODE,
            UserManager.DISALLOW_USB_FILE_TRANSFER, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
    };

    /** Set by the emulator tests only: leaves adb usable while locked. */
    static final String KEEP_ADB = "keepAdb";

    private static volatile boolean pairingDialog;
    private static String applied = "";
    private static boolean kiosk;

    private Guard() {}

    static DevicePolicyManager dpm(Context c) { return c.getSystemService(DevicePolicyManager.class); }
    static ComponentName admin(Context c) { return new ComponentName(c, AdminReceiver.class); }
    static boolean owner(Context c) { return dpm(c).isDeviceOwnerApp(c.getPackageName()); }

    static boolean inLockTask(Context c) {
        return c.getSystemService(ActivityManager.class).getLockTaskModeState()
                == ActivityManager.LOCK_TASK_MODE_LOCKED;
    }

    /** Puts the phone's rules in line with whether the app is locked. Cheap when nothing changed. */
    static synchronized void sync(Context c, boolean locked) {
        if (!owner(c)) return;
        boolean blocking = Store.get(c).cfg().blockApps && Store.get(c).appsLocked(System.currentTimeMillis());
        boolean guarded = locked || blocking;
        if (applied.equals(locked + "|" + guarded)) return;
        DevicePolicyManager d = dpm(c);
        ComponentName a = admin(c);
        Store store = Store.get(c);
        boolean keepAdb = store.num(KEEP_ADB) == 1;
        Bundle have = d.getUserRestrictions(a);
        for (String r : RULES) rule(store, d, a, have, r, locked);
        for (String r : SHARED_RULES) {
            rule(store, d, a, have, r, guarded && !(keepAdb && r.equals(UserManager.DISALLOW_DEBUGGING_FEATURES)));
        }
        step(store, "uninstall block", () -> d.setUninstallBlocked(a, c.getPackageName(), guarded));
        step(store, "lock task features", () -> d.setLockTaskFeatures(a,
                // The way back here from an allowed app.
                DevicePolicyManager.LOCK_TASK_FEATURE_HOME));
        step(store, "lock task apps", () -> d.setLockTaskPackages(a, locked ? kioskPackages(c) : new String[0]));
        step(store, "keyguard", () -> d.setKeyguardDisabled(a, locked));
        step(store, "status bar", () -> d.setStatusBarDisabled(a, locked));
        step(store, "home alias", () -> c.getPackageManager().setComponentEnabledSetting(home(c),
                locked ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP));
        step(store, "home app", () -> {
            d.clearPackagePersistentPreferredActivities(a, c.getPackageName());
            if (locked) {
                IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
                f.addCategory(Intent.CATEGORY_HOME);
                f.addCategory(Intent.CATEGORY_DEFAULT);
                d.addPersistentPreferredActivity(a, f, home(c));
            }
        });
        step(store, "location on", () -> d.setLocationEnabled(a, true));
        if (guarded) {
            step(store, "automatic time", () -> d.setAutoTimeEnabled(a, true));
        } else {
            // Leaves a way in from a computer if the app itself is what's broken.
            step(store, "adb", () -> d.setGlobalSetting(a, Settings.Global.ADB_ENABLED, "1"));
        }
        if (kiosk != locked || applied.isEmpty()) store.log(locked ? "Phone locked down" : "Phone released");
        kiosk = locked;
        applied = locked + "|" + guarded;
    }

    private static void rule(Store s, DevicePolicyManager d, ComponentName a, Bundle have, String r, boolean want) {
        step(s, r, () -> {
            if (want && !have.getBoolean(r)) d.addUserRestriction(a, r);
            if (!want && have.getBoolean(r)) d.clearUserRestriction(a, r);
        });
    }

    private static ComponentName home(Context c) { return new ComponentName(c, "app.pavlokguard.Home"); }

    /** This app, the allowed apps, and what a phone call needs. Settings only while its pairing question may appear. */
    private static String[] kioskPackages(Context c) {
        Set<String> p = new LinkedHashSet<>(Arrays.asList(c.getPackageName(), "com.android.phone",
                "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui"));
        ResolveInfo r = c.getPackageManager().resolveActivity(new Intent(EMERGENCY_DIAL), 0);
        if (r != null) {
            p.add(r.activityInfo.packageName);
        } else {
            String dialer = c.getSystemService(TelecomManager.class).getDefaultDialerPackage();
            if (dialer != null) p.add(dialer);
        }
        String phone = Apps.phone(c);
        if (phone != null) p.add(phone);
        p.addAll(Apps.allowed(c));
        if (Apps.installsOpen(Store.get(c), System.currentTimeMillis())) {
            p.addAll(AppRules.INSTALLERS);
            p.addAll(AppRules.INSTALL_SCREENS);
        }
        if (pairingDialog) p.add(SETTINGS_APP);
        return p.toArray(new String[0]);
    }

    static synchronized void allowPairingDialog(Context c, boolean allow) {
        if (pairingDialog == allow) return;
        pairingDialog = allow;
        updateKiosk(c);
    }

    /** Puts a change to the allowed apps into effect during a lock. */
    static synchronized void updateKiosk(Context c) {
        if (owner(c) && kiosk) {
            step(Store.get(c), "lock task apps", () -> dpm(c).setLockTaskPackages(admin(c), kioskPackages(c)));
        }
    }

    static void openEmergencyDialer(Context c) {
        Intent i = new Intent(EMERGENCY_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (i.resolveActivity(c.getPackageManager()) == null) {
            i = new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        c.startActivity(i);
    }

    private static void step(Store s, String what, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            s.log("Android refused \"" + what + "\": " + e.getMessage());
        }
    }
}

package app.pavlokguard;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Presses "Pair" when Android asks whether to pair with the watch. Android lets only its own apps answer that
 * question in code. Acts only while {@link WatchLink} is pairing, and only on a dialog that names the watch.
 */
public class PairHelper extends AccessibilityService {
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        EnforcerService s = EnforcerService.running;
        if (s == null || !s.watch.pairing()) return;
        for (AccessibilityWindowInfo w : getWindows()) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || !"com.android.settings".contentEquals(String.valueOf(root.getPackageName()))) continue;
            Cfg cfg = Store.get(this).cfg();
            boolean ours = !cfg.watchName.isEmpty() && !root.findAccessibilityNodeInfosByText(cfg.watchName).isEmpty()
                    || !root.findAccessibilityNodeInfosByText(cfg.watch).isEmpty();
            if (!ours) continue;
            List<AccessibilityNodeInfo> ok = root.findAccessibilityNodeInfosByViewId("android:id/button1");
            if (!ok.isEmpty() && ok.get(0).isEnabled() && ok.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Store.get(this).log("Answered Android's pairing question");
                return;
            }
        }
    }

    @Override public void onInterrupt() {}

    /** Switches this service on. Works once setup has granted WRITE_SECURE_SETTINGS over adb. */
    static boolean ensureOn(Context c) {
        String me = new ComponentName(c, PairHelper.class).flattenToString();
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on != null && on.contains(me)) return true;
        try {
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    on == null || on.isEmpty() ? me : on + ":" + me);
            Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }
}

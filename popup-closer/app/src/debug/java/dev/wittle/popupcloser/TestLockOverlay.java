package dev.wittle.popupcloser;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Debug build only. A full-screen, touchable app overlay, like another app's lock or PIN screen. Accessibility
 * reports such overlays as system windows; the closer must still close pop-ups opened over or under it.
 */
final class TestLockOverlay {
    private static TextView view;

    private TestLockOverlay() {}

    static void set(Context c, boolean on) {
        Context app = c.getApplicationContext();
        WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (!on) {
            if (view != null) {
                try { wm.removeViewImmediate(view); } catch (RuntimeException ignored) { }
                view = null;
                Log.i(DiagLog.TAG, "TESTLOCK removed");
            }
            return;
        }
        if (view != null) return;
        TextView tv = new TextView(app);
        tv.setText("Test lock overlay");
        tv.setTextSize(24);
        tv.setTextColor(Color.WHITE);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(Color.argb(200, 20, 20, 60));
        tv.setOnTouchListener((v, e) -> true);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.setTitle("TestLockOverlay");
        try {
            wm.addView(tv, lp);
            view = tv;
            Log.i(DiagLog.TAG, "TESTLOCK added");
        } catch (RuntimeException e) {
            Log.w(DiagLog.TAG, "TESTLOCK failed: " + e);
        }
    }
}

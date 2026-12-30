package app.sgtest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

/**
 * Puts a small bubble over whatever app is in front for 4 seconds, from the background, like a chat
 * head. It never takes the focus, so the app in front stays the one being used.
 */
public class PopReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        WindowManager wm = app.getSystemService(WindowManager.class);
        TextView t = new TextView(app);
        t.setText("bubble");
        t.setBackgroundColor(Color.rgb(200, 80, 0));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(300, 200,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.OPAQUE);
        p.gravity = Gravity.TOP | Gravity.END;
        p.y = 600;
        wm.addView(t, p);
        Handler h = new Handler(Looper.getMainLooper());
        // What Android's own dialogs and pop-ups announce when they show.
        h.postDelayed(() -> t.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED), 500);
        h.postDelayed(() -> wm.removeViewImmediate(t), 4000);
        Log.i("SGTest", "bubble shown");
    }
}

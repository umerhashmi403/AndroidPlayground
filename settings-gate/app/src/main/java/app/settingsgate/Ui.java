package app.settingsgate;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** Shared by every screen. */
final class Ui {

    private Ui() {}

    /**
     * Android 15 and later draw every screen under the title bar, the system bars and the keyboard.
     * This keeps the content between them, by putting it in a frame that leaves that space free.
     * The screen's ScrollView can't do it itself (it did until 2.15): only when a ScrollView gets
     * smaller does it scroll the field being typed in into view, so a field low on the screen used
     * to disappear behind the keyboard. Android's own frame, android.R.id.content, can't either: on
     * Android 15 to 17 it ignores the setting. Call it after setContentView.
     */
    static void fit(Activity a) {
        ViewGroup content = a.findViewById(android.R.id.content);
        View screen = content.getChildAt(0);
        content.removeView(screen);
        FrameLayout frame = new FrameLayout(a);
        frame.setFitsSystemWindows(true);
        int fill = ViewGroup.LayoutParams.MATCH_PARENT;
        frame.addView(screen, new FrameLayout.LayoutParams(fill, fill));
        content.addView(frame, new FrameLayout.LayoutParams(fill, fill));
    }
}

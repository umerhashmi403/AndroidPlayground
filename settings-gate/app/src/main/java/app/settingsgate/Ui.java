package app.settingsgate;

import android.app.Activity;

/** Shared by every screen. */
final class Ui {

    private Ui() {}

    /**
     * Android 15 and later draw every screen under the title bar, the system bars and the keyboard.
     * This keeps the content between them. The space is taken from the frame around the screen's
     * ScrollView, not from the ScrollView itself (as it was until 2.15): only when a ScrollView gets
     * smaller does it scroll the field being typed in into view, so a field low on the screen used
     * to disappear behind the keyboard. Call it after setContentView.
     */
    static void fit(Activity a) {
        a.findViewById(android.R.id.content).setFitsSystemWindows(true);
    }
}

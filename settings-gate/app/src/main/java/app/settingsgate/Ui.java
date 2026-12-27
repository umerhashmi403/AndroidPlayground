package app.settingsgate;

import android.view.View;

/** Shared by the screens that are built in code. */
final class Ui {

    private Ui() {}

    /**
     * Android 15 and later draw every screen under the title bar, the system bars and the keyboard.
     * This keeps the content between them, so its first lines can be read and its end reached.
     */
    static void fit(View content) {
        content.setFitsSystemWindows(true);
    }
}

package app.pavlokguard;

import android.app.Application;

/** If the app keeps crashing while the phone is locked to it, let the phone go rather than trap its wearer. */
public class App extends Application {
    private static final int CRASHES = 5;
    private static final long WITHIN = 10 * 60_000L;

    @Override public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler android = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                Store s = Store.get(this);
                long now = System.currentTimeMillis(), first = s.num("crashFrom");
                boolean same = first <= now && now - first < WITHIN;
                long n = same ? s.num("crashes") + 1 : 1;
                if (!same) s.num("crashFrom", now);
                s.num("crashes", n);
                s.log("Crash " + n + ": " + e);
                if (n >= CRASHES) EnforcerService.release(this, "Released: the app crashed " + n + " times");
            } catch (Throwable ignored) {
                // Nothing more can be done here; Android restarts the app.
            }
            if (android != null) android.uncaughtException(t, e);
        });
    }
}

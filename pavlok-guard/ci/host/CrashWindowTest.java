package app.pavlokguard;

import java.util.HashMap;
import java.util.Map;

/**
 * Runs the actual handler installed by App.onCreate at controlled times. This
 * source set is only compiled by ci/test_host.sh, never into an APK.
 */
public final class CrashWindowTest {
    private static void scenario(String name, int releaseAt, int... seconds) {
        Store.instance.numbers.clear();
        EnforcerService.releases = 0;
        int[] forwarded = {0};
        for (int i = 0; i < seconds.length; i++) {
            // Each new process starts with Android's handler and the same saved preferences.
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> forwarded[0]++);
            System.now = 1_800_000_000_000L + 1000L * seconds[i];
            new App().onCreate();
            Thread.getDefaultUncaughtExceptionHandler().uncaughtException(
                    Thread.currentThread(), new RuntimeException("test"));
            if (forwarded[0] != i + 1) throw new AssertionError(name + ": missing delegation");
            int expected = (releaseAt > 0 && i + 1 >= releaseAt) ? 1 : 0;
            if (EnforcerService.releases != expected) {
                throw new AssertionError(name + ": at t=" + seconds[i] + "s, crash " + (i + 1)
                        + " expected " + expected + " release(s), got " + EnforcerService.releases);
            }
        }
        java.lang.System.out.println("PASS " + name);
    }

    public static void main(String[] args) {
        Thread.UncaughtExceptionHandler saved = Thread.getDefaultUncaughtExceptionHandler();
        try {
            scenario("five quick crashes", 5, 0, 1, 2, 3, 4);
            scenario("five inside ten minutes", 5, 0, 120, 240, 360, 599);
            scenario("five too far apart", 0, 0, 160, 320, 480, 640);
            scenario("clock moved back before the window", 0, 120, 130, 140, 150, 100);
            // The first crash expires. The five at 540..602 s still fit in just 62 s.
            scenario("five spanning the first counter reset", 6, 0, 540, 550, 560, 601, 602);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(saved);
        }
    }
}

// Package-local doubles replace the clock, preference I/O and release side effects.
// The threshold, timestamps, reset policy and decision all come from the app.
final class System {
    static long now;
    static long currentTimeMillis() { return now; }
}

final class Store {
    static final Store instance = new Store();
    final Map<String, Long> numbers = new HashMap<>();
    static Store get(Object ignored) { return instance; }
    long num(String key) { return numbers.getOrDefault(key, 0L); }
    void num(String key, long value) { numbers.put(key, value); }
    void log(String ignored) {}
}

final class EnforcerService {
    static int releases;
    static void release(App app, String reason) { releases++; }
}

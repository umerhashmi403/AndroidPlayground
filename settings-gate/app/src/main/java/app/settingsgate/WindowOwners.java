package app.settingsgate;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Which app each window on screen belongs to (2.14.1). Reading a window waits for the app that owns
 * it, up to 5 seconds if that app is busy or frozen, and until 2.14 the watchdog read windows on its
 * main thread: a frozen app in front held up everything else it does, switching a blocker's
 * accessibility service back on included. Accessibility events name both the window and the app, so
 * the main thread only looks owners up; a window no event has named is read once on another thread.
 * (Recents Menu Guard had the same stall and the same cure, in 1.7.)
 */
final class WindowOwners {
    private static final int MAX = 300;
    private static final long SLOW_MS = 1000, RETRY_MS = 300, RETRY_SLOW_MS = 10_000;

    private final Map<Integer, String> owners = new ConcurrentHashMap<>();
    private final Set<Integer> reading = ConcurrentHashMap.newKeySet();
    /** When a window whose read came back empty may be read again. */
    private final Map<Integer, Long> readAfter = new ConcurrentHashMap<>();
    private final Handler handler;
    private final Runnable onLearned;
    private final ExecutorService readers = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "window-owner");
        t.setDaemon(true);
        return t;
    });

    /** {@code onLearned} runs on {@code handler} when a window that was asked about gets a name. */
    WindowOwners(Handler handler, Runnable onLearned) {
        this.handler = handler;
        this.onLearned = onLearned;
    }

    /** Every accessibility event goes through here first. */
    void note(AccessibilityEvent e) {
        CharSequence p = e.getPackageName();
        int id = e.getWindowId();
        if (p == null || p.length() == 0 || id < 0) return;
        if (owners.size() > MAX) owners.clear();
        owners.put(id, p.toString());
    }

    /** The app this window belongs to, or null if that isn't known yet. Never waits. */
    String of(AccessibilityWindowInfo w) {
        int id = w.getId();
        String owner = owners.get(id);
        if (owner == null) read(w, id);
        return owner;
    }

    private void read(AccessibilityWindowInfo w, int id) {
        Long after = readAfter.get(id);
        if (after != null && SystemClock.elapsedRealtime() < after || !reading.add(id)) return;
        try {
            readers.execute(() -> {
                long start = SystemClock.elapsedRealtime();
                String owner = null;
                try {
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null && root.getPackageName() != null) owner = root.getPackageName().toString();
                } catch (RuntimeException ignored) {
                }
                long now = SystemClock.elapsedRealtime(), took = now - start;
                if (owner == null) {
                    // Listed before it has any content, or its app doesn't answer.
                    if (readAfter.size() > MAX) readAfter.clear();
                    readAfter.put(id, now + (took >= SLOW_MS ? RETRY_SLOW_MS : RETRY_MS));
                } else {
                    owners.putIfAbsent(id, owner);
                    readAfter.remove(id);
                }
                reading.remove(id);
                if (took >= SLOW_MS) {
                    Log.i(Gate.TAG, "window " + id + " (" + (owner == null ? "no answer" : owner) + ") took " + took
                            + " ms to read; nothing waited for it");
                }
                if (owner != null) handler.post(onLearned);
            });
        } catch (RejectedExecutionException e) {
            reading.remove(id);
        }
    }

    void stop() {
        readers.shutdownNow();
    }
}

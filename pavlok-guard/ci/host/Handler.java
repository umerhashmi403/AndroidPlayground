package android.os;

import java.util.TreeMap;

/** Virtual time for the delayed tone callbacks. */
public class Handler {
    private final TreeMap<Long, Runnable> queue = new TreeMap<>();
    public boolean postDelayed(Runnable r, long delay) {
        queue.merge(delay, r, (a, b) -> () -> { a.run(); b.run(); });
        return true;
    }
    public void advanceTo(long time) {
        while (!queue.isEmpty() && queue.firstKey() <= time) queue.pollFirstEntry().getValue().run();
    }
}

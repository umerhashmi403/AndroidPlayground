package app.settingsgate;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Background threads. */
final class Workers {

    private Workers() {}

    /**
     * One background thread, taking its work in order. Work handed over once it's shut down is
     * dropped. An ordinary executor throws then, and until 2.15 that crashed the watchdog when an
     * accessibility event reached it just after Android had closed it.
     */
    static ExecutorService single() {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(),
                new ThreadPoolExecutor.DiscardPolicy());
    }
}

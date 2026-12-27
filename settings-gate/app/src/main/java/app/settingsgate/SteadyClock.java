package app.settingsgate;

/**
 * A clock for timers that changing the phone's date or time can't shorten. While the phone stays on
 * it follows the time since boot and ignores the wall clock. Across a restart it adds the wall-clock
 * time that passed since the last reading, never a negative amount: a clock set back (or one that
 * starts wrong until the network corrects it) makes a timer longer, not shorter.
 *
 * Pure, so the unit tests can run it. All times in milliseconds.
 */
final class SteadyClock {
    final long steady, wall, elapsed;
    final int boot;

    SteadyClock(long steady, long wall, long elapsed, int boot) {
        this.steady = steady;
        this.wall = wall;
        this.elapsed = elapsed;
        this.boot = boot;
    }

    /** The reading after {@code last} (null for a new timer, which starts at the wall clock). */
    static SteadyClock next(SteadyClock last, long wall, long elapsed, int boot) {
        if (last == null) return new SteadyClock(wall, wall, elapsed, boot);
        long passed = boot == last.boot && elapsed >= last.elapsed
                ? elapsed - last.elapsed
                : Math.max(0, wall - last.wall);
        return new SteadyClock(last.steady + passed, wall, elapsed, boot);
    }

    /** True if the wall clock moved by itself since {@code saved}: that reading must be replaced now. */
    boolean jumpedSince(SteadyClock saved) {
        return saved == null || boot != saved.boot
                || Math.abs((wall - saved.wall) - (steady - saved.steady)) > 5_000;
    }

    String store() {
        return steady + " " + wall + " " + elapsed + " " + boot;
    }

    static SteadyClock load(String s) {
        if (s == null) return null;
        String[] p = s.trim().split(" ");
        if (p.length != 4) return null;
        try {
            return new SteadyClock(Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]),
                    Integer.parseInt(p[3]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

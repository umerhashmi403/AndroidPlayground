package app.settingsgate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One planned stretch of video blocking (2.14): when it starts and ends, which apps it covers, how
 * much video they may play, and how long an app stays closed after that.
 *
 * Anyone can plan one while none is waiting or running. From then on, without the password, it can
 * only get stricter: start sooner, end later, cover more apps, allow less video, close for longer.
 * Every minute that was going to be blocked stays blocked, so starting sooner never brings the end
 * forward. Pure, so the unit tests can run it; times are on the {@link SteadyClock}.
 */
final class VideoPlan {
    static final long MINUTE = 60_000L;
    static final int MIN_ALLOWED_S = 5, MAX_ALLOWED_S = 3600;
    static final int MAX_CLOSED_MIN = 24 * 60;
    /** The longest wait or length anyone can type: a slip of the finger shouldn't cost a year. */
    static final long MAX_SPAN_MIN = 30 * 24 * 60;

    enum State { NONE, WAITING, RUNNING }

    static final VideoPlan EMPTY = new VideoPlan(0, 0, 10, 5, false, Collections.emptySet());

    final long start, end;
    final int allowedS, closedMin;
    final boolean every;
    final Set<String> apps;

    VideoPlan(long start, long end, int allowedS, int closedMin, boolean every, Set<String> apps) {
        this.start = start;
        this.end = end;
        this.allowedS = Math.max(MIN_ALLOWED_S, Math.min(MAX_ALLOWED_S, allowedS));
        this.closedMin = Math.max(0, Math.min(MAX_CLOSED_MIN, closedMin));
        this.every = every;
        this.apps = Collections.unmodifiableSet(new LinkedHashSet<>(apps));
    }

    State state(long now) {
        if (end <= start || now >= end) return State.NONE;
        return now < start ? State.WAITING : State.RUNNING;
    }

    boolean coversSomething() {
        return every || !apps.isEmpty();
    }

    /** What a change made without the password ends up as. */
    static VideoPlan tightened(VideoPlan old, VideoPlan wanted, long now) {
        if (old.state(now) == State.NONE) return wanted;
        Set<String> all = new LinkedHashSet<>(old.apps);
        all.addAll(wanted.apps);
        return new VideoPlan(Math.min(old.start, wanted.start), Math.max(old.end, wanted.end),
                Math.min(old.allowedS, wanted.allowedS), Math.max(old.closedMin, wanted.closedMin),
                old.every || wanted.every, all);
    }

    /** The parts of a change that need the password, in words. */
    static List<String> loosened(VideoPlan old, VideoPlan wanted, long now) {
        List<String> out = new ArrayList<>();
        State s = old.state(now);
        if (s == State.NONE) return out;
        if (s == State.WAITING && wanted.start > old.start) out.add("starting later");
        // Starting sooner with the same length would end sooner; the old end is kept, no refusal.
        if (wanted.end < old.end && !(s == State.WAITING && wanted.start < old.start)) out.add("ending sooner");
        if (wanted.allowedS > old.allowedS) out.add("allowing more video");
        if (wanted.closedMin < old.closedMin) out.add("closing apps for less time");
        if (old.every && !wanted.every) out.add("leaving out other apps");
        if (!wanted.apps.containsAll(old.apps)) out.add("unticking apps");
        return out;
    }

    // ---- typed lengths of time ----------------------------------------------------------------

    /** "90" (minutes), "2h", "1d 6h", "1h30m" -> minutes, or -1 if it isn't one. */
    static long parseMinutes(String text) {
        if (text == null) return -1;
        String t = text.trim().toLowerCase(Locale.US).replace(" ", "");
        if (t.isEmpty() || t.length() > 12) return -1;
        if (t.matches("[0-9]+")) return bounded(Long.parseLong(t));
        if (!t.matches("([0-9]+d)?([0-9]+h)?([0-9]+m)?")) return -1;
        long total = 0, n = 0;
        for (char ch : t.toCharArray()) {
            if (ch >= '0' && ch <= '9') {
                n = n * 10 + (ch - '0');
            } else {
                total += n * (ch == 'd' ? 24 * 60 : ch == 'h' ? 60 : 1);
                n = 0;
            }
        }
        return bounded(total);
    }

    private static long bounded(long minutes) {
        return minutes > MAX_SPAN_MIN ? -1 : minutes;
    }

    static String formatMinutes(long m) {
        if (m < 120) return Long.toString(m);
        StringBuilder b = new StringBuilder();
        if (m >= 24 * 60) b.append(m / (24 * 60)).append("d ");
        if (m / 60 % 24 > 0) b.append(m / 60 % 24).append("h ");
        if (m % 60 > 0) b.append(m % 60).append('m');
        return b.toString().trim();
    }

    // ---- storage -------------------------------------------------------------------------------

    String store() {
        return start + " " + end + " " + allowedS + " " + closedMin + " " + every + "\n"
                + String.join("\n", apps);
    }

    static VideoPlan load(String s) {
        if (s == null || s.isEmpty()) return EMPTY;
        List<String> lines = new ArrayList<>(Arrays.asList(s.split("\n")));
        String[] p = lines.remove(0).split(" ");
        if (p.length != 5) return EMPTY;
        lines.removeIf(String::isEmpty);
        try {
            return new VideoPlan(Long.parseLong(p[0]), Long.parseLong(p[1]), Integer.parseInt(p[2]),
                    Integer.parseInt(p[3]), Boolean.parseBoolean(p[4]), new LinkedHashSet<>(lines));
        } catch (NumberFormatException e) {
            return EMPTY;
        }
    }
}

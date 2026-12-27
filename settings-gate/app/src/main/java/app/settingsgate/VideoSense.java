package app.settingsgate;

import java.util.Arrays;

/**
 * Decides from a run of small screen readings whether an app is playing a video, and for how long
 * (2.14). Android tells no app that another one is playing a video, so the watchdog compares
 * shrunken screenshots: a video keeps a good part of the window changing.
 *
 * With media sound playing a small moving part is enough (a video inside a page); an even smaller
 * one (a clip playing inside a chat bubble) has to change the same spots again and again, which
 * text arriving line by line doesn't. Without sound it
 * takes a bigger one to start with, so that a small animation or a sticker doesn't count. Either way
 * it has to keep moving: a page that changes at a tap moves once and is still again, and counts for
 * nothing. Readings taken while the person scrolls say nothing either way. Pure, so the unit tests
 * can run it.
 */
final class VideoSense {
    /** Share of the window that must change between two readings. */
    static final double WITH_SOUND = 0.05, SILENT = 0.10;
    /** With sound: this much is enough if the spots that changed twice lately cover AGAIN. */
    static final double SMALL = 0.01, AGAIN = 0.025;
    static final long AGAIN_MS = 6_500;
    /** It's a video once three readings within this long moved; those then count too. */
    static final long START_MS = 5_000;
    /** A quiet scene: with sound still playing, video counts on for this long without movement. */
    static final long QUIET_MS = 6_000;
    /** A silent video may move less than SILENT now and then: this much, for this long. */
    static final double SILENT_ON = 0.03;
    static final long SILENT_QUIET_MS = 3_500;
    /** The count starts over after this long without video. */
    static final long RESET_MS = 30_000;
    /** Longest gap credited between two readings. */
    static final long MAX_STEP_MS = 4_000;
    /** A cell changed if its brightness (0-255) moved by at least this much. */
    static final int CELL_CHANGE = 9;

    private long watched, lastAt = -1, lastMoving = -1, lastVideo = -1;
    /** Whether it's been moving long enough to be a video; until then, the last two moving readings. */
    private boolean started;
    private long one = -1, oneStep, two = -1, twoStep;
    /** When each cell last changed, and the time before that. */
    private long[] changedAt, changedBefore;

    /**
     * The share of the window whose cells changed at least twice in the last few seconds, this
     * comparison included.
     */
    double again(long at, int[] before, int[] after, boolean[] mask) {
        if (before == null || after == null || before.length != after.length) return 0;
        if (changedAt == null || changedAt.length != after.length) {
            changedAt = new long[after.length];
            changedBefore = new long[after.length];
            Arrays.fill(changedAt, Long.MIN_VALUE / 2);
            Arrays.fill(changedBefore, Long.MIN_VALUE / 2);
        }
        int cells = 0, twice = 0;
        for (int i = 0; i < after.length; i++) {
            if (mask != null && !mask[i]) continue;
            cells++;
            if (Math.abs(after[i] - before[i]) >= CELL_CHANGE) {
                changedBefore[i] = changedAt[i];
                changedAt[i] = at;
            }
            if (at - changedBefore[i] <= AGAIN_MS) twice++;
        }
        return cells == 0 ? 0 : (double) twice / cells;
    }

    void reading(long at, double moving, boolean sound, boolean unclear) {
        reading(at, moving, 0, sound, unclear);
    }

    /**
     * One reading. {@code again}: the share that keeps changing; {@code unclear}: scrolling, or the
     * window just opened or moved.
     */
    void reading(long at, double moving, double again, boolean sound, boolean unclear) {
        if (lastAt >= 0 && at - lastAt >= RESET_MS) reset(); // the app was closed or left for a while
        long step = lastAt < 0 ? 0 : Math.min(at - lastAt, MAX_STEP_MS);
        lastAt = at;
        if (unclear) {
            if (lastVideo >= 0) lastVideo += step; // neither counts nor runs down the reset
            return;
        }
        boolean moved = moving >= (sound ? WITH_SOUND : SILENT)
                || sound && moving >= SMALL && again >= AGAIN;
        boolean video;
        if (started) {
            video = moved || (sound ? at - lastMoving <= QUIET_MS
                    : moving >= SILENT_ON && at - lastMoving <= SILENT_QUIET_MS);
            started = video;
        } else {
            video = moved && two >= 0 && at - two <= START_MS;
            if (video) {
                watched += oneStep + twoStep;
                started = true;
                one = two = -1;
            } else if (moved) {
                two = one;
                twoStep = oneStep;
                one = at;
                oneStep = step;
            }
        }
        if (moved) lastMoving = at;
        if (video) {
            watched += step;
            lastVideo = at;
        } else if (lastVideo >= 0 && at - lastVideo >= RESET_MS) {
            watched = 0;
            lastVideo = -1;
        }
    }

    long watchedMs() {
        return watched;
    }

    void reset() {
        watched = 0;
        lastAt = lastMoving = lastVideo = one = two = -1;
        started = false;
        changedAt = changedBefore = null;
    }

    /**
     * The share of a window's cells that changed between two brightness grids. {@code mask} marks
     * the window's own cells (not covered by another window); null counts every cell.
     */
    static double changed(int[] before, int[] after, boolean[] mask) {
        if (before == null || after == null || before.length != after.length) return 0;
        int cells = 0, moved = 0;
        for (int i = 0; i < after.length; i++) {
            if (mask != null && !mask[i]) continue;
            cells++;
            if (Math.abs(after[i] - before[i]) >= CELL_CHANGE) moved++;
        }
        return cells == 0 ? 0 : (double) moved / cells;
    }
}

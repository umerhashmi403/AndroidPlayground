package app.settingsgate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class VideoTest {
    private static final long M = VideoPlan.MINUTE;
    private static final long NOW = 1_800_000_000_000L;

    private static Set<String> apps(String... a) {
        return new HashSet<>(Arrays.asList(a));
    }

    private static VideoPlan plan(long startMin, long endMin, int allowed, int closed, String... a) {
        return new VideoPlan(NOW + startMin * M, NOW + endMin * M, allowed, closed, false, apps(a));
    }

    // ---- the plan

    @Test
    public void statesFollowTheClock() {
        VideoPlan p = plan(10, 70, 10, 5, "a");
        assertEquals(VideoPlan.State.WAITING, p.state(NOW));
        assertEquals(VideoPlan.State.RUNNING, p.state(NOW + 10 * M));
        assertEquals(VideoPlan.State.RUNNING, p.state(NOW + 70 * M - 1));
        assertEquals(VideoPlan.State.NONE, p.state(NOW + 70 * M));
        assertEquals(VideoPlan.State.NONE, VideoPlan.EMPTY.state(NOW));
    }

    @Test
    public void startingSoonerNeverEndsSooner() {
        VideoPlan old = plan(60, 120, 10, 5, "a");
        VideoPlan now = VideoPlan.tightened(old, plan(0, 60, 10, 5, "a"), NOW); // x 60 -> 0, y still 60
        assertEquals(NOW, now.start);
        assertEquals(NOW + 120 * M, now.end);
        assertTrue(VideoPlan.loosened(old, plan(0, 60, 10, 5, "a"), NOW).isEmpty());
    }

    @Test
    public void withoutThePasswordOnlyStricter() {
        VideoPlan old = plan(10, 70, 10, 5, "a", "b");
        VideoPlan wanted = plan(20, 60, 30, 1, "a", "c");
        VideoPlan got = VideoPlan.tightened(old, wanted, NOW);
        assertEquals(old.start, got.start);
        assertEquals(old.end, got.end);
        assertEquals(10, got.allowedS);
        assertEquals(5, got.closedMin);
        assertEquals(apps("a", "b", "c"), got.apps);
        assertEquals(5, VideoPlan.loosened(old, wanted, NOW).size());

        VideoPlan stricter = plan(5, 90, 5, 30, "a", "b", "c");
        got = VideoPlan.tightened(old, stricter, NOW);
        assertEquals(stricter.start, got.start);
        assertEquals(stricter.end, got.end);
        assertEquals(5, got.allowedS);
        assertEquals(30, got.closedMin);
        assertTrue(VideoPlan.loosened(old, stricter, NOW).isEmpty());
    }

    @Test
    public void everyAppCannotBeUndoneWhilePlanned() {
        VideoPlan old = new VideoPlan(NOW, NOW + 60 * M, 10, 5, true, Collections.emptySet());
        VideoPlan got = VideoPlan.tightened(old, plan(0, 60, 10, 5, "a"), NOW + 1);
        assertTrue(got.every);
        assertEquals(apps("a"), got.apps);
    }

    @Test
    public void anyMinuteThatWasBlockedStaysBlocked() {
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 20_000; i++) {
            long s = r.nextInt(100) - 20, e = s + 1 + r.nextInt(100);
            long s2 = r.nextInt(100), e2 = s2 + 1 + r.nextInt(100);
            VideoPlan old = plan(s, e, 10, 5, "a");
            if (old.state(NOW) == VideoPlan.State.NONE) continue;
            VideoPlan got = VideoPlan.tightened(old, plan(s2, e2, 10, 5, "a"), NOW);
            for (long m = 0; m < 200; m++) {
                if (old.state(NOW + m * M) == VideoPlan.State.RUNNING) {
                    assertEquals(VideoPlan.State.RUNNING, got.state(NOW + m * M));
                }
            }
        }
    }

    @Test
    public void afterItEndsAnythingGoes() {
        VideoPlan old = plan(-60, 0, 5, 60, "a", "b");
        VideoPlan wanted = plan(30, 40, 60, 0, "c");
        VideoPlan got = VideoPlan.tightened(old, wanted, NOW);
        assertEquals(wanted.store(), got.store());
        assertTrue(VideoPlan.loosened(old, wanted, NOW).isEmpty());
    }

    @Test
    public void storesAndLoads() {
        VideoPlan p = new VideoPlan(NOW, NOW + M, 12, 3, true, apps("a.b", "c.d"));
        assertEquals(p.store(), VideoPlan.load(p.store()).store());
        assertEquals(apps("a.b", "c.d"), VideoPlan.load(p.store()).apps);
        assertTrue(VideoPlan.load(plan(0, 1, 10, 5).store()).apps.isEmpty());
        assertFalse(VideoPlan.load("").coversSomething());
        assertFalse(VideoPlan.load("rubbish").coversSomething());
    }

    @Test
    public void typedTimes() {
        assertEquals(90, VideoPlan.parseMinutes("90"));
        assertEquals(0, VideoPlan.parseMinutes("0"));
        assertEquals(120, VideoPlan.parseMinutes(" 2h "));
        assertEquals(1800, VideoPlan.parseMinutes("1d 6h"));
        assertEquals(95, VideoPlan.parseMinutes("1h35m"));
        for (String bad : new String[] {"", "h", "-5", "1.5h", "2x", "31d", "999999999999", "5h2d", null}) {
            assertEquals(String.valueOf(bad), -1, VideoPlan.parseMinutes(bad));
        }
        for (long m : new long[] {0, 5, 119, 120, 150, 1440, 1801, 43200}) {
            assertEquals(m, VideoPlan.parseMinutes(VideoPlan.formatMinutes(m)));
        }
    }

    // ---- the clock

    @Test
    public void changingTheClockDoesNotMoveTheTimer() {
        SteadyClock c = SteadyClock.next(null, NOW, 1_000, 3);
        assertEquals(NOW, c.steady);
        SteadyClock later = SteadyClock.next(c, NOW + 5 * 3_600_000L, 61_000, 3); // set forward 5 h
        assertEquals(NOW + 60_000, later.steady);
        assertTrue(later.jumpedSince(c));
        later = SteadyClock.next(c, NOW - 5 * 3_600_000L, 61_000, 3);             // set back 5 h
        assertEquals(NOW + 60_000, later.steady);
        assertFalse(SteadyClock.next(c, NOW + 60_000, 61_000, 3).jumpedSince(c));
    }

    @Test
    public void aRestartAddsTheTimeThatPassed() {
        SteadyClock c = SteadyClock.next(null, NOW, 900_000, 3);
        assertEquals(NOW + 120_000, SteadyClock.next(c, NOW + 120_000, 20_000, 4).steady);
        // A clock that starts wrong after the restart never shortens the timer.
        SteadyClock wrong = SteadyClock.next(c, 0, 20_000, 4);
        assertEquals(NOW, wrong.steady);
        assertEquals(NOW + 10_000, SteadyClock.next(wrong, NOW + 200_000, 30_000, 4).steady);
        // Set forward, noticed while on, then restarted: only the real time counts.
        SteadyClock forward = SteadyClock.next(c, NOW + 86_400_000L, 905_000, 3);
        assertEquals(NOW + 5_000 + 60_000, SteadyClock.next(forward, NOW + 86_400_000L + 60_000, 9_000, 4).steady);
        assertEquals(c.store(), SteadyClock.load(c.store()).store());
        assertNull(SteadyClock.load("1 2 3"));
    }

    // ---- noticing a video

    private static long watch(VideoSense s, long from, int readings, double moving, boolean sound, boolean unclear) {
        long t = from;
        for (int i = 0; i < readings; i++, t += 1500) s.reading(t, moving, sound, unclear);
        return t;
    }

    @Test
    public void videoAddsUp() {
        VideoSense s = new VideoSense();
        watch(s, 0, 9, 0.30, true, false);
        assertEquals(12_000, s.watchedMs());
        s = new VideoSense();
        watch(s, 0, 9, 0.07, true, false);   // a small one inside a page, with sound
        assertEquals(12_000, s.watchedMs());
        s = new VideoSense();
        watch(s, 0, 9, 0.07, false, false);  // the same without sound: an animation, not counted
        assertEquals(0, s.watchedMs());
        s = new VideoSense();
        watch(s, 0, 9, 0.30, false, false);  // a silent video
        assertEquals(12_000, s.watchedMs());
    }

    @Test
    public void aSilentVideoInAWebPageCounts() {
        // Readings from Chrome playing a muted clip across the page (Android 15 test run).
        double[] seen = {0.27, 0.14, 0.10, 0.11, 0.11, 0.13, 0.14, 0.23, 0.10, 0.09, 0.11, 0.08};
        VideoSense s = new VideoSense();
        for (int i = 0; i < seen.length; i++) s.reading(i * 1500L, seen[i], false, false);
        assertEquals(16_500, s.watchedMs());
        // A spinner or a small sticker never starts the count, however long it moves.
        s = new VideoSense();
        watch(s, 0, 200, 0.08, false, false);
        assertEquals(0, s.watchedMs());
    }

    @Test
    public void musicOverAStillPageIsNotVideo() {
        VideoSense s = new VideoSense();
        watch(s, 0, 100, 0.01, true, false);
        assertEquals(0, s.watchedMs());
    }

    /** Feeds 20 comparisons of a 36 x 80 screen, with sound; {@code draw} changes the picture. */
    private static long screen(java.util.function.BiConsumer<Integer, int[]> draw) {
        VideoSense s = new VideoSense();
        int[] before = new int[36 * 80];
        for (int i = 0; i < 20; i++) {
            int[] after = before.clone();
            draw.accept(i, after);
            double moving = VideoSense.changed(before, after, null), again = s.again(i * 1500L, before, after, null);
            s.reading(i * 1500L, moving, again, true, false);
            before = after;
        }
        return s.watchedMs();
    }

    private static void fill(int[] grid, int x0, int x1, int y0, int y1, java.util.function.IntSupplier v) {
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) grid[y * 36 + x] = v.getAsInt();
    }

    @Test
    public void aClipInsideAChatBubbleCounts() {
        // Google Messages on Android 15 plays a clip in its bubble, about 6% of the screen, of which
        // 1-4% of the screen changes between readings.
        java.util.Random r = new java.util.Random(1);
        long ms = screen((i, g) -> {
            for (int y = 60; y < 70; y++) for (int x = 1; x < 19; x++) if (r.nextInt(100) < 45) g[y * 36 + x] = r.nextInt(256);
        });
        org.junit.Assert.assertTrue("counted " + ms, ms >= 20_000 && ms <= 28_500);
    }

    @Test
    public void textArrivingWithMusicOnIsNotVideo() {
        java.util.Random r = new java.util.Random(2);
        // A new line of text at every reading, down the page.
        assertEquals(0, screen((i, g) -> fill(g, 0, 36, 2 + 2 * i, 4 + 2 * i, () -> r.nextInt(256))));
        // A music app's moving bars and progress line: small, however long they move.
        assertEquals(0, screen((i, g) -> {
            fill(g, 2, 6, 70, 74, () -> r.nextInt(256));
            fill(g, i, i + 1, 76, 77, () -> 255);
        }));
    }

    @Test
    public void turningPagesIsNotVideo() {
        for (boolean music : new boolean[] {true, false}) {
            VideoSense s = new VideoSense();
            double[] page = {0.60, 0.0, 0.01, 0.0};           // a new page every 6 s
            double[] slow = {0.40, 0.25, 0.0, 0.0};           // one that loads in two steps
            for (int i = 0; i < 200; i++) s.reading(i * 1500L, page[i % 4], music, false);
            assertEquals(0, s.watchedMs());
            s = new VideoSense();
            for (int i = 0; i < 200; i++) s.reading(i * 1500L, slow[i % 4], music, false);
            assertEquals(0, s.watchedMs());
        }
    }

    @Test
    public void scrollingDoesNotCount() {
        VideoSense s = new VideoSense();
        watch(s, 0, 40, 0.9, true, true);
        assertEquals(0, s.watchedMs());
    }

    @Test
    public void quietScenesCountOnlyWithSoundAndNotForLong() {
        VideoSense s = new VideoSense();
        long t = watch(s, 0, 3, 0.30, true, false); // 3 s
        t = watch(s, t, 3, 0.0, true, false);       // still picture, sound on: goes on
        assertEquals(7_500, s.watchedMs());
        watch(s, t, 40, 0.0, true, false);          // music goes on over a still page: stops, starts over
        assertEquals(0, s.watchedMs());
    }

    @Test
    public void aShortPauseKeepsTheCountALongOneClearsIt() {
        VideoSense s = new VideoSense();
        long t = watch(s, 0, 5, 0.30, true, false); // 6 s
        t = watch(s, t, 8, 0.0, false, false);      // paused 12 s
        assertEquals(6_000, s.watchedMs());
        watch(s, t, 3, 0.30, true, false);
        assertEquals(10_500, s.watchedMs());
        s.reading(1_000_000, 0.30, true, false);    // back much later: starts over
        assertEquals(0, s.watchedMs());
    }

    @Test
    public void comparesOnlyTheWindowsOwnCells() {
        int[] a = {10, 10, 10, 10}, b = {10, 60, 10, 90};
        assertEquals(0.5, VideoSense.changed(a, b, null), 1e-9);
        assertEquals(1.0, VideoSense.changed(a, b, new boolean[] {false, true, false, false}), 1e-9);
        assertEquals(0.0, VideoSense.changed(a, b, new boolean[4]), 1e-9);
        assertEquals(0.0, VideoSense.changed(null, b, null), 1e-9);
        assertEquals(0.0, VideoSense.changed(a, new int[] {10, 14, 6, 10}, null), 1e-9);
    }
}

package app.settingsgate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.Test;

/** 2.15: settings saved to a file and imported again. */
public class SettingsFileTest {
    private static final String SELF = "app.settingsgate";
    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes();
    private static final byte[] OTHER_KEY = "another phone's key, 32 bytes...".getBytes();
    private static final long T = 1_800_000_000_000L, MIN = 60_000L;

    /** A phone fresh from setup. */
    private static SettingsFile fresh() {
        SettingsFile s = new SettingsFile();
        s.protectedApps = new ArrayList<>();
        s.expected = new LinkedHashSet<>();
        s.paused = new ArrayList<>(Arrays.asList(Gate.DEFAULT_GUARDED.split("\n")));
        s.options = new LinkedHashMap<>();
        for (String o : SettingsFile.OPTIONS) s.options.put(o, true);
        s.rules = new LinkedHashMap<>();
        for (String r : SettingsFile.allRules()) s.rules.put(r, true);
        s.limits = new LinkedHashMap<>();
        s.sites = new ArrayList<>();
        s.media = new LinkedHashSet<>();
        s.pickers = new LinkedHashSet<>();
        s.files = false;
        s.video = VideoPlan.EMPTY;
        return s;
    }

    /** One that has been in use, with something in every part. */
    private static SettingsFile full() {
        SettingsFile s = fresh();
        s.protectedApps = new ArrayList<>(Arrays.asList("com.stay.focused", "dev.blocker"));
        s.expected = new LinkedHashSet<>(Arrays.asList("accessibility service dev.blocker/.A11y",
                "running dev.blocker/.A11y", "device admin com.stay.focused/com.lib.Admin",
                "display over other apps dev.blocker", "permission dev.blocker android.permission.POST_NOTIFICATIONS",
                "unrestricted battery " + SELF));
        s.paused = new ArrayList<>(Arrays.asList("com.android.settings", "com.samsung.android.lool"));
        s.options.put(Gate.OPT_ADMIN_TRIP, false);
        s.rules.put("no_safe_boot", false);
        s.limits.put("com.android.chrome", 45);
        s.limits.put("com.game", 0);
        s.sites = new ArrayList<>(Arrays.asList("example.com", "youtube.com/watch?v=AbC", "reddit.com/r/All"));
        s.media = new LinkedHashSet<>(Collections.singletonList("com.chat"));
        s.pickers = new LinkedHashSet<>(Collections.singletonList("com.maps"));
        s.files = true;
        s.video = new VideoPlan(T - 10 * MIN, T + 90 * MIN, 12, 7, false, Collections.singleton("com.chat"));
        return s;
    }

    private static String text(SettingsFile s) {
        return s.write(Arrays.asList("saved 2026-12-31 11:00:00 -0600", "app 2.15.0", "phone samsung S24"), KEY);
    }

    private static SettingsFile reread(SettingsFile s) {
        SettingsFile.Opened o = SettingsFile.read(text(s));
        assertNull(o.error);
        assertEquals(Collections.emptyList(), o.ignored);
        return o.settings;
    }

    private static List<String> diff(SettingsFile now, SettingsFile then, boolean onlyCheck) {
        List<String> out = new ArrayList<>();
        for (SettingsFile.Change c : SettingsFile.changes(now, then, p -> p, t -> "t" + (t - T) / MIN, T)) {
            if (!onlyCheck || c.check) out.add(c.text);
        }
        return out;
    }

    private static void same(SettingsFile a, SettingsFile b) {
        assertEquals(Collections.emptyList(), diff(a, b, false));
        assertEquals(a.protectedApps, b.protectedApps);
        assertEquals(a.expected, b.expected);
        assertEquals(a.paused, b.paused);
        assertEquals(a.options, b.options);
        assertEquals(a.rules, b.rules);
        assertEquals(a.limits, b.limits);
        assertEquals(a.sites, b.sites);
        assertEquals(a.media, b.media);
        assertEquals(a.pickers, b.pickers);
        assertEquals(a.files, b.files);
    }

    // ---- the file ----------------------------------------------------------------------------

    @Test
    public void whatIsSavedComesBack() {
        same(full(), reread(full()));
        assertEquals(full().video.store(), reread(full()).video.store());
        same(fresh(), reread(fresh()));
    }

    @Test
    public void importedOnAFreshPhoneItGivesTheSameSettings() {
        SettingsFile then = SettingsFile.after(fresh(), reread(full()), false, SELF, T);
        assertEquals(full().sites, then.sites);
        assertEquals(full().limits, then.limits);
        assertEquals(full().expected, then.expected);
        assertEquals(full().rules, then.rules);
        assertEquals(full().options, then.options);
        assertEquals("a plan that's still on carries on, with the same end", T + 90 * MIN, then.video.end);
        assertEquals(T, then.video.start);
        // And importing it again changes nothing.
        same(then, SettingsFile.after(then, reread(full()), false, SELF, T));
        assertSame(then.video, SettingsFile.after(then, reread(full()), false, SELF, T).video);
    }

    @Test
    public void theSealNoticesChanges() {
        String t = text(full());
        assertEquals(SettingsFile.Seal.INTACT, SettingsFile.read(t).seal(KEY));
        assertEquals(SettingsFile.Seal.INTACT, SettingsFile.read("\uFEFF" + t.replace("\n", "\r\n")).seal(KEY));
        assertEquals(SettingsFile.Seal.CHANGED, SettingsFile.read(t.replace("example.com\n", "")).seal(KEY));
        assertEquals(SettingsFile.Seal.CHANGED, SettingsFile.read(t.replace("chrome 45", "chrome 450")).seal(KEY));
        assertEquals(SettingsFile.Seal.CHANGED, SettingsFile.read(t.replace("# Not in here", "# In here")).seal(KEY));
        assertEquals(SettingsFile.Seal.ELSEWHERE, SettingsFile.read(t).seal(OTHER_KEY));
        assertEquals(SettingsFile.Seal.ELSEWHERE, SettingsFile.read(t).seal(null));
        assertEquals(SettingsFile.Seal.NONE, SettingsFile.read(t.substring(0, t.indexOf("[seal]"))).seal(KEY));
        // Settings added after the seal: they'd count, so the file mustn't look intact.
        SettingsFile.Opened added = SettingsFile.read(t + "[daily limits]\ncom.sneaky 1440\n");
        assertTrue(added.seal(KEY) != SettingsFile.Seal.INTACT);
        added = SettingsFile.read(t + "\n[seal]\n" + t.substring(t.indexOf("[seal]\n") + 7));
        assertTrue(added.seal(KEY) != SettingsFile.Seal.INTACT);
    }

    @Test
    public void theFileGivesNothingAwayAboutTheKey() {
        String t = text(full());
        assertFalse(t.contains(new String(KEY)));
        assertEquals(16, SettingsFile.keyId(KEY).length());
    }

    @Test
    public void otherFilesAreRefused() {
        for (String s : new String[] {"", "hello", "\0\1\2\3", "PK\3\4", "{\"a\":1}", "[protected apps]\n",
                "Settings Gate settings", "Settings Gate settings\nformat 0\n[rules]\nno_safe_boot off",
                "Settings Gate settings\nformat x\n[rules]\nno_safe_boot off", "Settings Gate settings\nformat 1\n"}) {
            SettingsFile.Opened o = SettingsFile.read(s);
            assertNotNull("accepted: " + s, o.error);
        }
        assertTrue(SettingsFile.read("Settings Gate settings\nformat 2\n[rules]\nno_safe_boot off").error.contains("newer"));
        char[] big = new char[SettingsFile.MAX_CHARS + 1];
        Arrays.fill(big, 'a');
        assertTrue(SettingsFile.read(new String(big)).error.contains("too big"));
    }

    @Test
    public void aMissingPartIsLeftAloneAndAnEmptyOneIsEmptied() {
        String head = "Settings Gate settings\nformat 1\n";
        SettingsFile now = full();
        SettingsFile then = SettingsFile.after(now, SettingsFile.read(head + "[daily limits]\ncom.game 10\n").settings, false, SELF, T);
        assertEquals(Collections.singletonList("Daily limit for com.android.chrome: 45 min → none"),
                diff(now, then, true).subList(1, 2));
        assertEquals(now.sites, then.sites);
        assertEquals(now.protectedApps, then.protectedApps);
        assertEquals(now.expected, then.expected);
        assertSame(now.video, then.video);
        then = SettingsFile.after(now, SettingsFile.read(head + "[blocked sites]\n").settings, false, SELF, T);
        assertEquals(Collections.emptyList(), then.sites);
        assertEquals(3, diff(now, then, true).size());
    }

    @Test
    public void unreadableLinesAreReportedAndNeverEmptyAPart() {
        String head = "Settings Gate settings\nformat 1\n";
        SettingsFile.Opened o = SettingsFile.read(head + "[blocked sites]\n???\nnot a site at all\n[daily limits]\ncom.a 5\ncom.b lots\n"
                + "com.c 99999\n[rules]\nno_such_rule on\n[something new]\nx y\n[expected to stay on]\nmakes coffee com.a\n");
        assertNull(o.error);
        assertNull(o.settings.sites);
        assertNull(o.settings.rules);
        assertNull(o.settings.expected);
        assertEquals(Collections.singletonMap("com.a", 5), o.settings.limits);
        assertEquals(7, o.ignored.size());
        SettingsFile then = SettingsFile.after(full(), o.settings, false, SELF, T);
        assertEquals(full().sites, then.sites);
        assertEquals(full().rules, then.rules);
    }

    /** Whatever happens to a file, reading it never fails and never invents settings. */
    @Test
    public void damagedFilesAreHandled() {
        String t = text(full());
        Random r = new Random(7);
        int changed = 0;
        for (int i = 0; i < 4000; i++) {
            StringBuilder b = new StringBuilder(t);
            for (int n = 1 + r.nextInt(6); n > 0; n--) {
                int at = r.nextInt(b.length());
                switch (r.nextInt(4)) {
                    case 0: b.setCharAt(at, (char) r.nextInt(300)); break;
                    case 1: b.setLength(Math.max(1, at)); break;
                    case 2: b.insert(at, "\n"); break;
                    default: b.delete(at, Math.min(b.length(), at + 1 + r.nextInt(40)));
                }
                if (b.length() == 0) b.append('x');
            }
            SettingsFile.Opened o = SettingsFile.read(b.toString());
            assertEquals(o.error == null, o.settings != null && o.error == null);
            if (o.error != null) continue;
            // Line endings may differ; anything that counts may not.
            if (o.seal(KEY) == SettingsFile.Seal.INTACT) same(full(), o.settings);
            else changed++;
            SettingsFile then = SettingsFile.after(full(), o.settings, r.nextBoolean(), SELF, T);
            assertFalse(then.protectedApps.contains(SELF));
            assertFalse(then.paused.isEmpty());
            for (int m : then.limits.values()) assertTrue(m >= 0 && m <= Limits.MAX_MINUTES);
            assertTrue("a running plan never ends sooner", then.video.end >= full().video.end);
            diff(full(), then, false);
        }
        assertTrue("only " + changed, changed > 2000);
    }

    @Test
    public void textFromAFileCantDisguiseItself() {
        assertEquals("a?b?c", SettingsFile.clean("a\u202Eb\nc", 50));
        assertEquals("aaa…", SettingsFile.clean("aaaaaaa", 3));
    }

    // ---- what gets looser ----------------------------------------------------------------------

    @Test
    public void everythingLooserIsMarked() {
        // From the full phone to a fresh one: everything there was is taken away.
        List<String> d = diff(full(), SettingsFile.after(full(), reread(fresh()), false, SELF, T), true);
        String all = String.join("\n", d);
        for (String s : new String[] {"Stop protecting com.stay.focused", "Stop protecting dev.blocker",
                "Daily limit for com.android.chrome: 45 min → none", "Daily limit for com.game: 0 min → none",
                "Unblock example.com", "Unblock youtube.com/watch?v=AbC", "Allow photos and videos again for com.chat",
                "No longer pause the photo picker while com.maps is open", "Pause the Files picker too: on → off"}) {
            assertTrue(s + " not in:\n" + all, d.contains(s));
        }
        assertFalse("the unprotected apps' items aren't listed one by one", all.contains("dev.blocker, "));
        assertTrue(all.contains("Battery")); // Settings Gate's own item
        // Switching protections and rules back on isn't looser.
        assertFalse(all.contains("off → on"));
    }

    @Test
    public void switchesGoTheRightWay() {
        SettingsFile now = fresh(), file = fresh();
        file.options.put(Gate.OPT_LOCKDOWN, false);
        file.options.put(Gate.OPT_UPDATES, false);
        file.rules.put("no_install_apps", false);
        List<String> d = diff(now, SettingsFile.after(now, file, false, SELF, T), true);
        assertEquals(2, d.size());
        assertEquals("Tamper lockdown: on → off", d.get(0));
        assertTrue(d.get(1).endsWith("on → off"));
        assertEquals("updates the other way round", Collections.singletonList("Allow app updates while app installs are locked: off → on"),
                diff(file, SettingsFile.after(file, now, false, SELF, T), true));
    }

    @Test
    public void protectingAnAppIsMarkedToo() {
        SettingsFile file = fresh();
        file.protectedApps.add("com.social");
        List<String> d = diff(fresh(), SettingsFile.after(fresh(), file, false, SELF, T), true);
        assertEquals(1, d.size());
        assertTrue(d.get(0).startsWith("Protect com.social"));
        file.protectedApps.add(SELF);
        file.paused.add(SELF);
        SettingsFile then = SettingsFile.after(fresh(), file, false, SELF, T);
        assertFalse(then.protectedApps.contains(SELF));
        assertFalse(then.paused.contains(SELF));
    }

    // ---- keeping what's stricter -----------------------------------------------------------------

    @Test
    public void keepingWhatIsStricterOnlyAdds() {
        SettingsFile now = full(), file = fresh();
        file.limits.put("com.android.chrome", 60);
        file.limits.put("com.new", 15);
        file.sites.add("news.com");
        file.options.put(Gate.OPT_LOCKDOWN, false);
        file.options.put(Gate.OPT_UPDATES, false);
        file.rules.put("no_factory_reset", false);
        SettingsFile then = SettingsFile.after(now, reread(file), true, SELF, T);
        assertEquals(Collections.emptyList(), diff(now, then, true));
        assertEquals(Integer.valueOf(45), then.limits.get("com.android.chrome"));
        assertEquals(Integer.valueOf(15), then.limits.get("com.new"));
        assertEquals(4, then.sites.size());
        assertTrue(then.options.get(Gate.OPT_LOCKDOWN));
        assertFalse("not allowing updates is stricter", then.options.get(Gate.OPT_UPDATES));
        assertTrue(then.rules.get("no_factory_reset"));
        assertTrue("on in the file, off here", then.rules.get("no_safe_boot"));
        assertTrue(then.files);
        // An app with a limit isn't freed of it by being protected.
        file.protectedApps.add("com.game");
        file.protectedApps.add("com.more");
        then = SettingsFile.after(now, file, true, SELF, T);
        assertFalse(then.protectedApps.contains("com.game"));
        assertTrue(then.protectedApps.contains("com.more"));
    }

    /** For any two phones: with "keep what's stricter" nothing but newly protected apps needs a look. */
    @Test
    public void keepingNeverLoosens() {
        Random r = new Random(11);
        for (int i = 0; i < 3000; i++) {
            SettingsFile now = random(r), file = random(r);
            SettingsFile then = SettingsFile.after(now, file, true, SELF, T);
            for (String s : diff(now, then, true)) assertTrue(s, s.startsWith("Protect "));
            for (String p : then.protectedApps) {
                if (now.protectedApps.contains(p)) continue;
                assertFalse(now.limits.containsKey(p) || now.media.contains(p) || now.pickers.contains(p));
            }
            // Without it, the phone ends up with exactly what the file says.
            SettingsFile exact = SettingsFile.after(now, file, false, SELF, T);
            assertEquals(file.limits, exact.limits);
            assertEquals(file.sites, exact.sites);
            assertEquals(file.rules, exact.rules);
            assertEquals(file.options, exact.options);
            assertEquals(new LinkedHashSet<>(file.protectedApps), new LinkedHashSet<>(exact.protectedApps));
        }
    }

    private static SettingsFile random(Random r) {
        SettingsFile s = fresh();
        for (int i = 0; i < 6; i++) {
            String p = "app.n" + i;
            if (r.nextInt(3) == 0) {
                s.protectedApps.add(p);
                if (r.nextBoolean()) s.expected.add("usage access " + p);
                if (r.nextBoolean()) s.expected.add("not paused " + p);
                continue;
            }
            if (r.nextBoolean()) s.limits.put(p, r.nextInt(100));
            if (r.nextBoolean()) s.media.add(p);
            if (r.nextBoolean()) s.pickers.add(p);
            if (r.nextBoolean()) s.sites.add("site" + i + ".com");
        }
        for (Map.Entry<String, Boolean> e : s.rules.entrySet()) e.setValue(r.nextBoolean());
        for (Map.Entry<String, Boolean> e : s.options.entrySet()) e.setValue(r.nextBoolean());
        s.files = r.nextBoolean();
        return s;
    }

    // ---- video blocking --------------------------------------------------------------------------

    private static VideoPlan plan(long from, long until, int allowed, String... apps) {
        Set<String> a = new LinkedHashSet<>(Arrays.asList(apps));
        return new VideoPlan(from, until, allowed, 5, false, a);
    }

    @Test
    public void aVideoPlanIsNeverEndedByAnImport() {
        VideoPlan running = plan(T - MIN, T + 60 * MIN, 10, "a.b");
        assertSame(running, SettingsFile.videoAfter(running, null, T));
        assertSame(running, SettingsFile.videoAfter(running, plan(0, 0, 60, "c.d"), T));
        assertSame(running, SettingsFile.videoAfter(running, plan(T - 99 * MIN, T - 9 * MIN, 5, "c.d"), T));
        assertSame("shorter and looser", running, SettingsFile.videoAfter(running, plan(T - MIN, T + 5 * MIN, 60, "a.b"), T));
        VideoPlan v = SettingsFile.videoAfter(running, plan(T, T + 120 * MIN, 60, "c.d"), T);
        assertEquals(T + 120 * MIN, v.end);
        assertEquals(10, v.allowedS);
        assertTrue(v.apps.containsAll(Arrays.asList("a.b", "c.d")));
    }

    @Test
    public void aVideoPlanFromAFile() {
        VideoPlan none = plan(0, 0, 10);
        VideoPlan v = SettingsFile.videoAfter(none, plan(T + 5 * MIN, T + 60 * MIN, 20, "a.b"), T);
        assertEquals(T + 5 * MIN, v.start);
        assertEquals(T + 60 * MIN, v.end);
        // Over: only its settings.
        v = SettingsFile.videoAfter(none, plan(T - 60 * MIN, T - MIN, 20, "a.b"), T);
        assertEquals(0, v.end);
        assertEquals(20, v.allowedS);
        // A file can't bring a plan nobody could have typed.
        long month = VideoPlan.MAX_SPAN_MIN * MIN;
        assertEquals(0, SettingsFile.videoAfter(none, plan(T + month + MIN, T + month + 2 * MIN, 20, "a.b"), T).end);
        SettingsFile.Opened o = SettingsFile.read("Settings Gate settings\nformat 1\n[video blocking]\nallowed 10\nclosed 5\n"
                + "every on\nfrom 5\nuntil 9000000000000000\n");
        assertEquals(0, o.settings.video.end);
        assertTrue(o.settings.video.every);
    }

    @Test
    public void aPlanThatStartedReadsAsNow() {
        SettingsFile now = fresh();
        List<String> d = diff(now, SettingsFile.after(now, full(), false, SELF, T), false);
        assertTrue(d.get(d.size() - 1), d.get(d.size() - 1).startsWith("Video blocking from now to t90: com.chat, 12 s"));
    }
}

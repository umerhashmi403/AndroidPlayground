package app.settingsgate;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Settings Gate's settings as a text file (2.15): writing one, reading one back, and working out
 * what importing it would change. Saving needs no password; importing does.
 *
 * What isn't in it: the password (not even its hash, which could be guessed at on a computer), reset
 * protection (a wrong account there can lock the phone for good), today's used time, unlocks and
 * lockdowns, and anything given in Android's own Settings.
 *
 * The file can be edited, so it's sealed with a key that never leaves the phone: an import says
 * whether it's just as this Settings Gate saved it, and always lists what would get looser.
 *
 * Pure, so the unit tests can run it. In a file a video plan's times are wall-clock times.
 */
final class SettingsFile {
    static final String FIRST_LINE = "Settings Gate settings";
    static final int FORMAT = 1;
    /** Far more than any real file; anything bigger isn't one. */
    static final int MAX_CHARS = 1_000_000;

    private static final String S_PROTECTED = "protected apps", S_EXPECTED = "expected to stay on",
            S_PAUSED = "paused while settings is locked", S_OPTIONS = "protections", S_RULES = "rules",
            S_LIMITS = "daily limits", S_SITES = "blocked sites", S_MEDIA = "photos and videos blocked",
            S_PICKERS = "photo picker paused", S_FILES = "files picker paused too", S_VIDEO = "video blocking",
            S_SEAL = "seal";

    static final List<String> OPTIONS = Collections.unmodifiableList(Arrays.asList(Gate.OPT_GUARD,
            Gate.OPT_PIN_REBOOT, Gate.OPT_PERMIT_A11Y, Gate.OPT_LOCKDOWN, Gate.OPT_ADMIN_TRIP, Gate.OPT_UPDATES));

    static List<String> allRules() {
        List<String> out = new ArrayList<>(Arrays.asList(Gate.HARDENING));
        Collections.addAll(out, Gate.APP_RULES);
        Collections.addAll(out, Gate.SETTINGS_RULES);
        return out;
    }

    private static final List<String> ITEMS = Arrays.asList("accessibility service ", "running ",
            "device admin ", "notification access ", "display over other apps ", "usage access ", "exact alarms ",
            "modify system settings ", "not paused ", "unrestricted battery ", "keeps permissions if unused ",
            "permission ");

    // Null: the file has no such section, so that part of the phone stays as it is.
    List<String> protectedApps;
    Set<String> expected;
    List<String> paused;
    Map<String, Boolean> options;
    Map<String, Boolean> rules;
    Map<String, Integer> limits;
    List<String> sites;
    Set<String> media;
    Set<String> pickers;
    Boolean files;
    VideoPlan video;

    // ---- writing -----------------------------------------------------------------------------

    /** {@code about}: "saved ...", "app ...", "phone ..." lines, only shown when it's opened. */
    String write(List<String> about, byte[] key) {
        StringBuilder b = new StringBuilder(FIRST_LINE).append("\nformat ").append(FORMAT).append('\n');
        for (String a : about) b.append(a.replace('\n', ' ')).append('\n');
        b.append("\n# To use it: Settings Gate, Save or import settings. Importing needs the password.\n"
                + "# Not in here: the password, reset protection, and permissions given in Android's Settings.\n"
                + "# A section that's left out stays as it is on the phone; an empty one is emptied there.\n");
        section(b, S_PROTECTED, protectedApps);
        section(b, S_EXPECTED, expected);
        section(b, S_PAUSED, paused);
        section(b, S_OPTIONS, switches(options));
        section(b, S_RULES, switches(rules));
        section(b, S_LIMITS, limits == null ? null : limits.isEmpty() ? Collections.emptyList()
                : Arrays.asList(Limits.formatLimits(limits).split("\n")));
        section(b, S_SITES, sites);
        section(b, S_MEDIA, media);
        section(b, S_PICKERS, pickers);
        section(b, S_FILES, files == null ? null : Collections.singletonList(files ? "on" : "off"));
        if (video != null) {
            List<String> v = new ArrayList<>(Arrays.asList("allowed " + video.allowedS, "closed " + video.closedMin,
                    "every " + (video.every ? "on" : "off")));
            if (video.end > video.start) v.addAll(Arrays.asList("from " + video.start, "until " + video.end));
            for (String a : video.apps) v.add("app " + a);
            section(b, S_VIDEO, v);
        }
        String body = b.append('\n').toString();
        return body + "[" + S_SEAL + "]\n" + keyId(key) + " " + mac(key, body) + "\n";
    }

    private static void section(StringBuilder b, String name, Collection<String> lines) {
        if (lines == null) return;
        b.append("\n[").append(name).append("]\n");
        for (String l : lines) b.append(l).append('\n');
    }

    private static List<String> switches(Map<String, Boolean> m) {
        if (m == null) return null;
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Boolean> e : m.entrySet()) out.add(e.getKey() + " " + (e.getValue() ? "on" : "off"));
        return out;
    }

    // ---- the seal ----------------------------------------------------------------------------

    /** What the seal says about a file. */
    enum Seal {
        /** Just as this Settings Gate saved it. */
        INTACT,
        /** Saved by this Settings Gate and changed since. */
        CHANGED,
        /** Saved on another phone, or before a reset: its key is gone, so nobody can tell. */
        ELSEWHERE,
        /** No seal: cut short, or written by hand. */
        NONE
    }

    /** Names a key without giving anything away about it. */
    static String keyId(byte[] key) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(key)).substring(0, 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String mac(byte[] key, String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return hex(m.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    // ---- reading -----------------------------------------------------------------------------

    /** A file that was opened: either {@link #error}, or its settings and what's odd about it. */
    static final class Opened {
        String error;
        SettingsFile settings;
        /** "saved ...", "app ...", "phone ...", for showing; the file's own word, nothing more. */
        final List<String> about = new ArrayList<>();
        /** Lines that make no sense to this version; they're left out. */
        final List<String> ignored = new ArrayList<>();
        private String body, sealLine;

        Seal seal(byte[] key) {
            if (sealLine == null || body == null) return Seal.NONE;
            String[] p = sealLine.split(" ");
            if (p.length != 2) return Seal.NONE;
            if (key == null || !p[0].equals(keyId(key))) return Seal.ELSEWHERE;
            return MessageDigest.isEqual(p[1].getBytes(StandardCharsets.UTF_8),
                    mac(key, body).getBytes(StandardCharsets.UTF_8)) ? Seal.INTACT : Seal.CHANGED;
        }
    }

    static Opened read(String text) {
        Opened out = new Opened();
        if (text.length() > MAX_CHARS) {
            out.error = "This file is too big to be a Settings Gate settings file.";
            return out;
        }
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);
        if (!lines[0].trim().equals(FIRST_LINE)) {
            out.error = "This isn't a Settings Gate settings file.";
            return out;
        }
        int seal = text.lastIndexOf("\n[" + S_SEAL + "]\n");
        if (seal >= 0) {
            out.body = text.substring(0, seal + 1);
            String rest = text.substring(seal + S_SEAL.length() + 4);
            if (rest.endsWith("\n")) rest = rest.substring(0, rest.length() - 1);
            out.sealLine = rest; // anything added after the seal makes it more than one line: no seal
        }
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String current = null;
        int format = -1;
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (l.startsWith("[") && l.endsWith("]")) {
                current = l.substring(1, l.length() - 1).trim().toLowerCase(java.util.Locale.ROOT);
                if (!sections.containsKey(current)) sections.put(current, new ArrayList<>());
            } else if (current != null) {
                sections.get(current).add(l);
            } else if (l.startsWith("format ")) {
                format = number(l.substring(7), 0, Integer.MAX_VALUE);
            } else if (l.startsWith("saved ") || l.startsWith("app ") || l.startsWith("phone ")) {
                if (out.about.size() < 3) out.about.add(clean(l, 100));
            } else {
                out.ignored.add(clean(l, 80));
            }
        }
        if (format < 1) {
            out.error = "This settings file is damaged: it doesn't say which format it's in.";
            return out;
        }
        if (format > FORMAT) {
            out.error = "This file was saved by a newer Settings Gate. Update Settings Gate, then open it again.";
            return out;
        }
        out.settings = new SettingsFile();
        for (Map.Entry<String, List<String>> s : sections.entrySet()) out.settings.take(s.getKey(), s.getValue(), out.ignored);
        if (out.settings.isEmpty()) out.error = "There are no settings in this file.";
        return out;
    }

    private boolean isEmpty() {
        return protectedApps == null && expected == null && paused == null && options == null && rules == null
                && limits == null && sites == null && media == null && pickers == null && files == null
                && video == null;
    }

    /**
     * One section. A section whose lines are all unreadable counts as missing: taking it as empty would
     * unblock or unprotect everything in it.
     */
    private void take(String name, List<String> lines, List<String> ignored) {
        Set<String> good = new LinkedHashSet<>();
        Map<String, Boolean> sw = new LinkedHashMap<>();
        Map<String, Integer> lim = new LinkedHashMap<>();
        int bad = 0;
        for (String l : lines) {
            boolean ok = false;
            switch (name) {
                case S_PROTECTED: case S_PAUSED: case S_MEDIA: case S_PICKERS:
                    ok = isPackage(l);
                    if (ok) good.add(l);
                    break;
                case S_EXPECTED:
                    ok = isItem(l);
                    if (ok) good.add(l);
                    break;
                case S_OPTIONS: case S_RULES: {
                    String[] p = l.split("\\s+");
                    ok = p.length == 2 && (name.equals(S_OPTIONS) ? OPTIONS : allRules()).contains(p[0])
                            && (p[1].equals("on") || p[1].equals("off"));
                    if (ok) sw.put(p[0], p[1].equals("on"));
                    break;
                }
                case S_LIMITS: {
                    Map<String, Integer> one = Limits.parseLimits(l);
                    ok = one.size() == 1 && isPackage(one.keySet().iterator().next());
                    if (ok) lim.putAll(one);
                    break;
                }
                case S_SITES: {
                    String site = l.matches(".*[\\s,].*") ? null : Sites.normalizePage(l);
                    ok = site != null;
                    if (ok) good.add(site);
                    break;
                }
                case S_FILES:
                    ok = l.equals("on") || l.equals("off");
                    if (ok) files = l.equals("on");
                    break;
                case S_VIDEO: case S_SEAL:
                    ok = true;
                    break;
                default:
                    break;
            }
            if (!ok) {
                bad++;
                ignored.add("[" + clean(name, 40) + "] " + clean(l, 80));
            }
        }
        if (bad > 0 && bad == lines.size()) return;
        switch (name) {
            case S_PROTECTED: protectedApps = new ArrayList<>(good); break;
            case S_EXPECTED: expected = good; break;
            // Admin options doesn't take an empty list here either.
            case S_PAUSED: if (!good.isEmpty()) paused = new ArrayList<>(good); break;
            case S_OPTIONS: if (!sw.isEmpty()) options = sw; break;
            case S_RULES: if (!sw.isEmpty()) rules = sw; break;
            case S_LIMITS: limits = lim; break;
            case S_SITES: sites = new ArrayList<>(good); break;
            case S_MEDIA: media = good; break;
            case S_PICKERS: pickers = good; break;
            case S_VIDEO: takeVideo(lines, ignored); break;
            default: break;
        }
    }

    private void takeVideo(List<String> lines, List<String> ignored) {
        int allowed = -1, closed = -1;
        boolean every = false;
        long from = 0, until = 0;
        Set<String> apps = new LinkedHashSet<>();
        for (String l : lines) {
            String[] p = l.split("\\s+");
            boolean ok = p.length == 2;
            if (ok) {
                switch (p[0]) {
                    case "allowed": ok = (allowed = number(p[1], VideoPlan.MIN_ALLOWED_S, VideoPlan.MAX_ALLOWED_S)) >= 0; break;
                    case "closed": ok = (closed = number(p[1], 0, VideoPlan.MAX_CLOSED_MIN)) >= 0; break;
                    case "every": ok = p[1].equals("on") || p[1].equals("off"); every = p[1].equals("on"); break;
                    case "from": ok = (from = time(p[1])) > 0; break;
                    case "until": ok = (until = time(p[1])) > 0; break;
                    case "app": ok = isPackage(p[1]); if (ok) apps.add(p[1]); break;
                    default: ok = false;
                }
            }
            if (!ok) ignored.add("[" + S_VIDEO + "] " + clean(l, 80));
        }
        if (allowed < 0 || closed < 0) return;
        // Nobody can type a longer wait or length than this, so a file can't bring one either.
        boolean timed = from > 0 && until > from && until - from <= VideoPlan.MAX_SPAN_MIN * VideoPlan.MINUTE;
        video = new VideoPlan(timed ? from : 0, timed ? until : 0, allowed, closed, every, apps);
    }

    private static boolean isPackage(String s) {
        return s.length() <= 255 && Gate.PACKAGE_NAME.matcher(s).matches();
    }

    private static boolean isItem(String s) {
        if (s.length() > 600) return false;
        for (String i : ITEMS) {
            if (!s.startsWith(i)) continue;
            String[] rest = s.substring(i.length()).split(" ");
            return rest.length == (i.equals("permission ") ? 2 : 1) && isPackage(Gate.itemPackage(s));
        }
        return false;
    }

    private static int number(String s, int min, int max) {
        try {
            int n = Integer.parseInt(s.trim());
            return n < min || n > max ? -1 : n;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long time(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Text from a file, safe to show: no control or direction characters that could disguise it. */
    static String clean(String s, int max) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char ch = s.charAt(i);
            int t = Character.getType(ch);
            b.append(t == Character.CONTROL || t == Character.FORMAT || t == Character.LINE_SEPARATOR
                    || t == Character.PARAGRAPH_SEPARATOR ? '?' : ch);
        }
        return b.length() == max ? b.append('…').toString() : b.toString();
    }

    // ---- what the phone would end up with ------------------------------------------------------

    /**
     * The settings after importing {@code file} on a phone that has {@code now} (which has every
     * part). {@code keep}: whatever is stricter on the phone stays, so an import only adds. Either
     * way a video plan that's waiting or running can only get stricter: it's a promise with an end,
     * not a setting. {@code self}: Settings Gate's own package; {@code time}: now, on the wall clock.
     */
    static SettingsFile after(SettingsFile now, SettingsFile file, boolean keep, String self, long time) {
        SettingsFile out = new SettingsFile();
        Set<String> prot = new LinkedHashSet<>(file.protectedApps == null || keep ? now.protectedApps : file.protectedApps);
        if (file.protectedApps != null && keep) {
            for (String p : file.protectedApps) {
                // Protecting an app frees it from these, so that isn't stricter.
                if (!now.limits.containsKey(p) && !now.media.contains(p) && !now.pickers.contains(p)
                        && !now.video.apps.contains(p)) prot.add(p);
            }
        }
        prot.remove(self);
        out.protectedApps = new ArrayList<>(prot);
        Set<String> exp = new LinkedHashSet<>(file.expected == null || keep ? now.expected : file.expected);
        if (file.expected != null && keep) exp.addAll(file.expected);
        out.expected = Gate.stillExpected(new ArrayList<>(exp), out.protectedApps, self);
        out.paused = new ArrayList<>(union(now.paused, file.paused, keep));
        out.paused.remove(self);
        out.options = switched(now.options, file.options, keep);
        out.rules = switched(now.rules, file.rules, keep);
        out.limits = new LinkedHashMap<>(file.limits == null || keep ? now.limits : file.limits);
        if (file.limits != null && keep) {
            for (Map.Entry<String, Integer> e : file.limits.entrySet()) out.limits.merge(e.getKey(), e.getValue(), Math::min);
        }
        out.sites = new ArrayList<>(union(now.sites, file.sites, keep));
        out.media = union(now.media, file.media, keep);
        out.media.removeAll(prot);
        out.pickers = union(now.pickers, file.pickers, keep);
        out.pickers.removeAll(prot);
        out.files = file.files == null ? now.files : keep ? now.files || file.files : file.files;
        out.video = videoAfter(now.video, file.video, time);
        return out;
    }

    private static Set<String> union(Collection<String> now, Collection<String> file, boolean keep) {
        Set<String> out = new LinkedHashSet<>(file == null || keep ? now : file);
        if (file != null && keep) out.addAll(file);
        return out;
    }

    private static Map<String, Boolean> switched(Map<String, Boolean> now, Map<String, Boolean> file, boolean keep) {
        Map<String, Boolean> out = new LinkedHashMap<>(now);
        if (file == null) return out;
        for (Map.Entry<String, Boolean> e : file.entrySet()) {
            if (!out.containsKey(e.getKey())) continue;
            if (!keep || looserSwitch(e.getKey(), !e.getValue())) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** Whether having this switch at {@code on} is the looser way round. */
    static boolean looserSwitch(String name, boolean on) {
        return name.equals(Gate.OPT_UPDATES) ? on : !on;
    }

    static VideoPlan videoAfter(VideoPlan now, VideoPlan file, long time) {
        if (file == null) return now;
        // Its time is over (or it had none), or it would only start more than 30 days from now.
        boolean timed = file.state(time) != VideoPlan.State.NONE
                && file.start - time <= VideoPlan.MAX_SPAN_MIN * VideoPlan.MINUTE;
        VideoPlan then = now.state(time) != VideoPlan.State.NONE
                ? timed ? VideoPlan.tightened(now, file, time) : now
                : new VideoPlan(timed ? Math.max(file.start, time) : 0, timed ? file.end : 0, file.allowedS,
                        file.closedMin, file.every, file.apps);
        return samePlan(now, then, time) ? now : then;
    }

    /**
     * The same from now on: when it started doesn't matter once it has. Saved and opened again, a plan's
     * times can also be a moment apart, since the two clocks aren't read at once.
     */
    private static boolean samePlan(VideoPlan a, VideoPlan b, long time) {
        return a.allowedS == b.allowedS && a.closedMin == b.closedMin && a.every == b.every && a.apps.equals(b.apps)
                && Math.abs(Math.max(a.start, time) - Math.max(b.start, time)) < VideoPlan.MINUTE
                && Math.abs(Math.max(a.end, time) - Math.max(b.end, time)) < VideoPlan.MINUTE;
    }

    // ---- what would change ---------------------------------------------------------------------

    static final class Change {
        final String text;
        /** Makes something looser, or frees an app from other rules: listed first, for the password holder. */
        final boolean check;

        Change(String text, boolean check) {
            this.text = text;
            this.check = check;
        }
    }

    static String optionLabel(String o) {
        switch (o) {
            case Gate.OPT_GUARD: return "Watchdog";
            case Gate.OPT_PIN_REBOOT: return "Restart the phone if anything is pinned while Settings is locked";
            case Gate.OPT_PERMIT_A11Y: return "Only protected apps may switch on accessibility services";
            case Gate.OPT_LOCKDOWN: return "Tamper lockdown";
            case Gate.OPT_ADMIN_TRIP: return "Restart the phone if a protected app's device admin is switched off";
            case Gate.OPT_UPDATES: return "Allow app updates while app installs are locked";
            default: return o;
        }
    }

    /** {@code label}: an app's name for its package; {@code date}: a wall-clock time as text. */
    static List<Change> changes(SettingsFile now, SettingsFile then, Function<String, String> label,
            Function<Long, String> date, long time) {
        List<Change> out = new ArrayList<>();
        for (String p : then.protectedApps) {
            if (!now.protectedApps.contains(p)) {
                out.add(new Change("Protect " + label.apply(p) + " (it then works during a lockdown, may use "
                        + "accessibility, and can't have a daily limit)", true));
            }
        }
        for (String p : now.protectedApps) {
            if (!then.protectedApps.contains(p)) out.add(new Change("Stop protecting " + label.apply(p), true));
        }
        for (String e : then.expected) {
            if (!now.expected.contains(e)) out.add(new Change("Expect to stay on: " + item(e, label), false));
        }
        for (String e : now.expected) {
            String p = Gate.itemPackage(e);
            boolean gone = now.protectedApps.contains(p) && !then.protectedApps.contains(p);
            if (!then.expected.contains(e) && !gone) out.add(new Change("No longer expected to stay on: " + item(e, label), true));
        }
        listed(out, now.paused, then.paused, p -> "Pause while Settings is locked: " + label.apply(p),
                p -> "No longer pause while Settings is locked: " + label.apply(p));
        switchChanges(out, now.options, then.options, SettingsFile::optionLabel);
        switchChanges(out, now.rules, then.rules, Gate::ruleLabel);
        Set<String> limited = new LinkedHashSet<>(then.limits.keySet());
        limited.addAll(now.limits.keySet());
        for (String p : limited) {
            Integer a = now.limits.get(p), b = then.limits.get(p);
            if (java.util.Objects.equals(a, b)) continue;
            out.add(new Change("Daily limit for " + label.apply(p) + ": " + (a == null ? "none" : a + " min") + " → "
                    + (b == null ? "none" : b + " min"), b == null || a != null && b > a));
        }
        listed(out, now.sites, then.sites, s -> "Block " + clean(s, 200), s -> "Unblock " + clean(s, 200));
        listed(out, now.media, then.media, p -> "Block photos and videos for " + label.apply(p),
                p -> "Allow photos and videos again for " + label.apply(p));
        listed(out, now.pickers, then.pickers, p -> "Pause the photo picker while " + label.apply(p) + " is open",
                p -> "No longer pause the photo picker while " + label.apply(p) + " is open");
        if (!now.files.equals(then.files)) {
            out.add(new Change("Pause the Files picker too: " + (then.files ? "off → on" : "on → off"), !then.files));
        }
        if (!samePlan(now.video, then.video, time)) {
            VideoPlan v = then.video;
            List<String> names = new ArrayList<>();
            for (String p : v.apps) names.add(label.apply(p));
            out.add(new Change((v.state(time) == VideoPlan.State.NONE ? "Video blocking, for the next plan"
                    : "Video blocking from " + (v.start <= time ? "now" : date.apply(v.start)) + " to " + date.apply(v.end))
                    + ": " + (v.every ? "every app" : names.isEmpty() ? "no apps" : String.join(", ", names)) + ", "
                    + v.allowedS + " s of video, closed for " + v.closedMin + " min", false));
        }
        return out;
    }

    private static String item(String e, Function<String, String> label) {
        return Gate.itemLabel(e) + ", " + label.apply(Gate.itemPackage(e));
    }

    private static void listed(List<Change> out, Collection<String> now, Collection<String> then,
            Function<String, String> added, Function<String, String> removed) {
        for (String s : then) if (!now.contains(s)) out.add(new Change(added.apply(s), false));
        for (String s : now) if (!then.contains(s)) out.add(new Change(removed.apply(s), true));
    }

    private static void switchChanges(List<Change> out, Map<String, Boolean> now, Map<String, Boolean> then,
            Function<String, String> label) {
        for (Map.Entry<String, Boolean> e : then.entrySet()) {
            Boolean before = now.get(e.getKey());
            if (before == null || before.equals(e.getValue())) continue;
            out.add(new Change(label.apply(e.getKey()) + ": " + (e.getValue() ? "off → on" : "on → off"),
                    looserSwitch(e.getKey(), e.getValue())));
        }
    }
}

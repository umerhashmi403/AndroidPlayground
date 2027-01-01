package app.settingsgate;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Settings files on this phone (2.15): saving one, checking one against the phone, importing one. */
final class SettingsImport {

    private SettingsImport() {}

    // ---- saving ------------------------------------------------------------------------------

    /** The phone's settings, every part of them. */
    static SettingsFile current(Context c) {
        SettingsFile s = new SettingsFile();
        synchronized (Gate.class) {
            s.protectedApps = Gate.protectedPackages(c);
            s.expected = new LinkedHashSet<>(Gate.expected(c));
            s.paused = Gate.guardedPackages(c);
            s.options = new LinkedHashMap<>();
            for (String o : SettingsFile.OPTIONS) s.options.put(o, Gate.isOptOn(c, o));
            s.rules = new LinkedHashMap<>();
            for (String r : SettingsFile.allRules()) s.rules.put(r, Gate.isRuleOn(c, r));
            s.sites = Sites.sites(c);
            s.media = new LinkedHashSet<>(Media.apps(c));
            s.pickers = new LinkedHashSet<>(Pickers.apps(c));
            s.files = Pickers.filesOn(c);
        }
        s.limits = Limits.limits(c);
        s.video = shifted(VideoRule.plan(c), System.currentTimeMillis() - VideoRule.now(c));
        return s;
    }

    /** A plan with its times moved from the timer's clock to the wall clock, or back. */
    private static VideoPlan shifted(VideoPlan p, long by) {
        return p.end <= p.start ? p : new VideoPlan(p.start + by, p.end + by, p.allowedS, p.closedMin, p.every, p.apps);
    }

    /** Saves the settings to Downloads and returns the file's address (null if it couldn't). */
    static Uri save(Context c) {
        Date now = new Date();
        String version = "?";
        try {
            version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
        }
        List<String> about = Arrays.asList(
                "saved " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(now),
                "app " + version,
                "phone " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE);
        String name = "SettingsGate-settings-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now) + ".txt";
        Uri uri = Diagnostics.toDownloads(c, name, current(c).write(about, Gate.fileKey(c, true)));
        if (uri != null) BlockerLog.add(c, "Settings saved to Download/" + name);
        return uri;
    }

    // ---- opening -----------------------------------------------------------------------------

    /** Reads a chosen file (slow if it's in the cloud). */
    static SettingsFile.Opened open(Context c, Uri uri) {
        SettingsFile.Opened bad = new SettingsFile.Opened();
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("no stream");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > SettingsFile.MAX_CHARS * 2) break; // read() refuses it
            }
            return SettingsFile.read(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w(Gate.TAG, "can't read the chosen file", e);
            bad.error = "Couldn't read that file.";
            return bad;
        }
    }

    /** What importing a file would do on this phone right now. */
    static final class Prepared {
        SettingsFile now, then;
        List<SettingsFile.Change> changes;
        /** Newly expected by the file and off at the moment: with Settings locked, a lockdown at once. */
        final List<String> off = new ArrayList<>();
        final List<String> notes = new ArrayList<>();

        int toCheck() {
            int n = 0;
            for (SettingsFile.Change ch : changes) if (ch.check) n++;
            return n;
        }
    }

    /**
     * Fits a file to this phone. {@code keep}: whatever is stricter here stays. {@code leaveOff}: don't
     * expect what's off right now, so importing never starts a lockdown by itself.
     */
    static Prepared prepare(Context c, SettingsFile file, boolean keep, boolean leaveOff) {
        Prepared p = new Prepared();
        long time = System.currentTimeMillis();
        String self = c.getPackageName();
        p.now = current(c);
        p.then = SettingsFile.after(p.now, file, keep, self, time);

        // An app that isn't here can't be set up, and would start a lockdown soon after it's installed.
        List<String> absent = new ArrayList<>();
        for (String a : new ArrayList<>(p.then.protectedApps)) {
            if (p.now.protectedApps.contains(a) || Gate.isInstalled(c, a)) continue;
            p.then.protectedApps.remove(a);
            absent.add(a);
        }
        if (!absent.isEmpty()) {
            p.notes.add("Not installed here, so not protected: " + String.join(", ", absent)
                    + ". Install and set up, then import again.");
        }
        List<String> fresh = new ArrayList<>(p.then.protectedApps);
        fresh.removeAll(p.now.protectedApps);
        if (file.expected == null) for (String a : fresh) p.then.expected.addAll(Gate.defaultExpectations(c, a));

        Set<String> on = Gate.currentWatch(c, p.then.protectedApps);
        List<String> unknown = new ArrayList<>();
        java.util.Map<String, List<String>> offered = new java.util.HashMap<>();
        for (String item : new ArrayList<>(p.then.expected)) {
            String a = Gate.itemPackage(item);
            if (p.now.expected.contains(item)) continue;
            if (!a.equals(self) && !p.then.protectedApps.contains(a)) {
                p.then.expected.remove(item);
            } else if (a.equals(self) ? !item.equals("unrestricted battery " + self) : Gate.isInstalled(c, a)
                    && !offered.computeIfAbsent(a, x -> Gate.candidates(c, x)).contains(item)) {
                // Another version of the app: this could never be switched on.
                p.then.expected.remove(item);
                unknown.add(Gate.itemLabel(item) + ", " + name(c, a));
            } else if (!on.contains(item)) {
                p.off.add(item);
                if (leaveOff) p.then.expected.remove(item);
            }
        }
        if (!unknown.isEmpty()) {
            p.notes.add("The installed version doesn't offer these, so they're left out: " + String.join("; ", unknown) + ".");
        }
        Set<String> others = new LinkedHashSet<>(p.then.limits.keySet());
        others.addAll(p.then.media);
        others.addAll(p.then.pickers);
        others.addAll(p.then.video.apps);
        List<String> later = new ArrayList<>();
        for (String a : others) if (!Gate.isInstalled(c, a)) later.add(a);
        if (!later.isEmpty()) {
            p.notes.add("Not installed here; their limits and blocks count once they are: " + String.join(", ", later) + ".");
        }
        if (p.now.video.state(time) != VideoPlan.State.NONE && file.video != null) {
            p.notes.add("Video blocking is planned or running here. An import can make it stricter, never end it; "
                    + "Admin options can.");
        }
        p.changes = SettingsFile.changes(p.now, p.then, a -> name(c, a), t -> android.text.format.DateUtils.formatDateTime(
                c, t, android.text.format.DateUtils.FORMAT_SHOW_TIME | android.text.format.DateUtils.FORMAT_SHOW_DATE
                        | android.text.format.DateUtils.FORMAT_SHOW_YEAR | android.text.format.DateUtils.FORMAT_ABBREV_ALL), time);
        return p;
    }

    private static String name(Context c, String pkg) {
        String l = SettingsFile.clean(Limits.label(c, pkg), 40);
        return l.equals(pkg) ? pkg : l + " (" + pkg + ")";
    }

    /** Puts it in place. The caller has just checked the password and shown exactly these changes. */
    static void apply(Context c, Prepared p, String fileName) {
        VideoPlan v = p.then.video;
        String[] video = v == p.now.video ? null
                : VideoRule.forImport(c, shifted(v, VideoRule.now(c) - System.currentTimeMillis()));
        Gate.applyImport(c, p.then, video);
        BlockerLog.add(c, "Settings imported from " + SettingsFile.clean(fileName, 80) + " (password): "
                + p.changes.size() + (p.changes.size() == 1 ? " change" : " changes")
                + (p.toCheck() == 0 ? "" : ", " + p.toCheck() + " of them looser or freeing an app"));
        if (video != null) VideoRule.reload(c);
        Pickers.changed();
        Gate.enforce(c);
    }
}

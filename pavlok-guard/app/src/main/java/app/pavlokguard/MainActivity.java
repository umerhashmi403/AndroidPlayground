package app.pavlokguard;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.GeneralSecurityException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.UUID;

/**
 * Every screen. While locked, only changes that make things stricter are offered; {@link #edit} is the gate that
 * each loosening change goes through, and it checks again at the moment of saving.
 */
@SuppressLint("SetTextI18n")
public class MainActivity extends Activity {
    private static final String[] DAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    private static final String[] TYPES = {"Be at a place", "Stay away from a place", "Check in at buttons",
            "Beep the whole time"};
    private static final long HOLD_MS = 5_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Store store;
    private Ui v;
    /** Refreshes the open screen's live texts once a second. */
    private Runnable live;
    private Runnable back;
    private ScanCallback picking;

    static void show(Context c) {
        c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = Store.get(this);
        v = new Ui(this);
        EnforcerService.start(this);
        home();
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(second);
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(second);
        leaveScreen();
    }

    @Override public void onBackPressed() {
        if (back != null) back.run();
        else if (!store.locked(now())) super.onBackPressed();
    }

    private final Runnable second = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            ui.postDelayed(this, 1000);
            boolean locked = store.locked(now());
            if (Guard.owner(MainActivity.this) && locked != Guard.inLockTask(MainActivity.this)) {
                Guard.sync(MainActivity.this, locked);
                try {
                    if (locked) startLockTask(); else stopLockTask();
                } catch (IllegalStateException | SecurityException e) {
                    store.log("Lock task: " + e.getMessage());
                }
            }
            if (live != null) live.run();
        }
    };

    private static long now() { return System.currentTimeMillis(); }

    private void go(String title, Runnable backTo) {
        leaveScreen();
        back = backTo;
        live = null;
        v.screen(title, backTo);
    }

    /** Stops whatever only the current screen needed. */
    private void leaveScreen() {
        EnforcerService s = EnforcerService.running;
        if (s != null) { s.enrol = null; s.previewUntil = 0; }
        if (picking != null) {
            BluetoothLeScanner sc = scanner();
            if (sc != null) sc.stopScan(picking);
            picking = null;
        }
    }

    /** Runs a change that could loosen something, unless the app is locked. */
    private boolean edit(Runnable r) {
        if (store.locked(now())) {
            v.say("Locked. Unlock first, or wait for the lock to end.");
            return false;
        }
        r.run();
        saved();
        return true;
    }

    /** The same for app blocking and installs, which have their own password. */
    private boolean editApps(Runnable r) {
        String why = appsLockedBy();
        if (why != null) { v.say("Locked. " + why); return false; }
        r.run();
        saved();
        return true;
    }

    /** What to do or wait for before app blocking can be loosened; null if it can be now. */
    private String appsLockedBy() {
        Cfg g = store.cfg();
        long n = now(), held = store.num(Store.APPS_HELD);
        if (!store.appsLocked(n)) return null;
        if (g.lockActive(n)) return "Nothing can be unblocked until the timed lock ends, " + clock(g.lockEnd) + ".";
        if (held > n) return "Nothing can be unblocked until " + clock(held) + ", when the timed lock would have ended.";
        return store.apps.isSet() ? "Unlock app blocking with its password first." : "Unlock with the Pavlok password first.";
    }

    /** Runs a change that only makes things stricter; always allowed. */
    private void stricter(Runnable r) {
        r.run();
        saved();
    }

    private void saved() {
        store.save();
        EnforcerService s = EnforcerService.running;
        if (s != null) s.poke();
    }

    private String clock(long t) {
        boolean today = DateFormat.format("yyyyMMdd", t).toString().contentEquals(DateFormat.format("yyyyMMdd", now()));
        String time = DateFormat.getTimeFormat(this).format(new Date(t));
        return today ? time : DateFormat.format("EEE d MMM", t) + " " + time;
    }

    /** Rounded up to whole minutes, so the screen isn't redrawn every second. */
    private static String span(long ms) {
        long m = Math.max(0, (ms + 59_999) / 60_000), d = m / 1440, h = m / 60 % 24;
        if (d > 0) return d + " d " + h + " h";
        return h > 0 ? h + " h " + m % 60 + " min" : m + " min";
    }

    private static void put(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    private static String id() { return UUID.randomUUID().toString().substring(0, 8); }

    // ------------------------------------------------------------------------------------------ home

    private void home() {
        go("Pavlok Guard", null);
        LinearLayout c = v.card();
        TextView status = v.text(c, "", 20, R.color.text);
        TextView detail = v.text(c, "", 15, R.color.dim);
        TextView watch = v.text(c, "", 15, R.color.dim);
        TextView lock = v.text(c, "", 15, R.color.dim);
        TextView owner = v.text(c, "Not tamper-resistant yet: run the setup script from a computer.", 15, R.color.bad);
        Button enforce = v.button("", true, () -> {
            Cfg g = store.cfg();
            if (g.enforcing) edit(() -> g.enforcing = false);
            else stricter(() -> g.enforcing = true);
        });
        TextView blocking = v.text(c, "", 15, R.color.dim);
        Button unlock = v.button("Unlock with the Pavlok password", false, () ->
                v.password("Pavlok password", "Unlocks the phone, blocksets and settings for 10 minutes. Apps stay blocked.",
                        this::tryPassword));
        Button relock = v.button("Lock again now", false, () -> { store.pavlok.relock(); saved(); });
        v.button("Blocksets", false, this::rules);
        v.button("Lock for a set time", false, this::lockScreen);
        v.button("Block apps and installs", false, this::apps);
        v.button("Open an allowed app", false, this::openApps);
        v.button("Places", false, this::places);
        v.button("Check-in buttons", false, this::tags);
        v.button("Watch", false, this::watchScreen);
        v.button("Settings", false, this::settings);
        v.button("Log", false, this::logScreen);
        exitButton();
        v.button("Emergency call", false, () -> Guard.openEmergencyDialer(this));
        live = () -> {
            Cfg g = store.cfg();
            long n = now();
            EnforcerService s = EnforcerService.running;
            List<Engine.Broken> bad = s == null ? new ArrayList<>() : s.broken;
            boolean missing = s != null && s.watchMissing, beeping = missing;
            StringBuilder d = new StringBuilder();
            for (Engine.Broken b : bad) {
                beeping |= b.beeping();
                d.append(b.rule.name).append(": ").append(b.why);
                if (!b.beeping()) d.append(" (beeps in ").append(span(b.beepsAt - n)).append(")");
                d.append("\n");
            }
            if (missing) d.append("The watch is out of reach\n");
            if (s != null && g.enforcing) for (Cfg.Rule r : g.rules) {
                if (!r.on || r.type != Cfg.Rule.CHECK_IN) continue;
                Engine.World w = new Engine.World();
                w.now = n;
                w.presses.putAll(s.world().presses);
                long due = Engine.nextDue(r, w);
                if (due > n) d.append(r.name).append(": check in within ").append(span(due - n)).append("\n");
            }
            put(status, !g.enforcing ? "Beeping is off" : beeping ? "Beeping" : bad.isEmpty() ? "All good" : "Warning");
            status.setTextColor(getColor(!g.enforcing ? R.color.dim : beeping || !bad.isEmpty() ? R.color.bad : R.color.good));
            put(detail, d.toString().trim());
            Ui.gone(detail, d.length() == 0);
            put(watch, "Watch: " + watchState());
            boolean locked = store.locked(n);
            put(lock, g.lockActive(n) ? "Locked until " + clock(g.lockEnd) + " (" + span(g.lockEnd - n) + " left)"
                    : g.lockPending(n) ? "Lock starts " + clock(g.lockStart) + " and ends " + clock(g.lockEnd)
                    : locked ? "Locked with the Pavlok password"
                    : store.pavlok.isSet() ? "Unlocked for " + span(store.pavlok.until() - n) : "Not locked");
            put(blocking, !g.blockApps ? "Every app works" : store.appsLocked(n) ? "Inessential apps are blocked"
                    : store.apps.isSet() ? "Inessential apps are blocked; changes unlocked for " + span(store.apps.until() - n)
                    : "Inessential apps are blocked, without a password");
            Ui.gone(owner, Guard.owner(this));
            put(enforce, g.enforcing ? "Turn beeping off" : "Turn beeping on");
            Ui.gone(enforce, g.enforcing && locked);
            Ui.gone(unlock, !locked || !store.pavlok.isSet() || g.lockActive(n) && !g.passwordEndsLock);
            Ui.gone(relock, locked || !store.pavlok.isSet());
        };
        live.run();
    }

    private String watchState() {
        EnforcerService s = EnforcerService.running;
        if (store.cfg().watch.isEmpty()) return "none chosen";
        if (s == null || s.watch == null) return "starting";
        switch (s.watch.state()) {
            case READY: return "connected" + (s.watch.battery() >= 0 ? ", battery " + s.watch.battery() + "%" : "");
            case PAIRING: return "pairing";
            case OFF: return "Bluetooth is off";
            default: return "reconnecting";
        }
    }

    private void tryPassword(String pw) {
        String wrong = store.pavlok.check(pw.toCharArray(), now());
        if (wrong != null) { v.say(wrong); return; }
        Cfg g = store.cfg();
        if (g.lockActive(now())) {
            if (!g.passwordEndsLock) return;
            g.lockStart = g.lockEnd = 0;
            store.log("Timed lock ended with the password");
        }
        store.pavlok.unlock(now());
        saved();
    }

    /** Held, not tapped, and slow to act: easy to reach in trouble, poor as a way to dodge a beep. */
    @SuppressLint("ClickableViewAccessibility")
    private void exitButton() {
        int min = store.cfg().exitMin;
        long at = store.num("exitAt");
        if (at > 0) {
            LinearLayout c = v.card();
            v.text(c, "The phone unlocks and beeping stops at " + clock(at) + ". Blocked apps stay blocked.", 16, R.color.bad);
            v.button(c, "Cancel the emergency exit", false, () -> {
                store.num("exitAt", 0);
                store.log("Emergency exit cancelled");
                home();
            });
            return;
        }
        Button b = v.button("Emergency exit (hold 5 seconds)", false, () -> {});
        b.setTextColor(getColor(R.color.bad));
        Runnable go = () -> {
            store.num("exitAt", now() + min * 60_000L);
            store.log("Emergency exit started: " + min + " minutes to go");
            home();
        };
        b.setOnTouchListener((x, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                b.setText("Keep holding…");
                ui.postDelayed(go, HOLD_MS);
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                ui.removeCallbacks(go);
                b.setText("Emergency exit (hold 5 seconds)");
            }
            return false;
        });
        v.text("Unlocks the phone and stops the beeps " + min + " min after you hold it. No password needed. Blocked apps stay blocked.", 13, R.color.dim);
    }

    // ------------------------------------------------------------------------------------- blocksets

    private void rules() {
        go("Blocksets", this::home);
        Cfg g = store.cfg();
        if (g.rules.isEmpty()) v.text("A blockset is a rule for certain hours. Break it and the watch beeps every minute.", 15, R.color.dim);
        for (Cfg.Rule r : g.rules) {
            LinearLayout c = v.card();
            v.text(c, r.name + (r.on ? "" : " (off)"), 18, R.color.text);
            v.text(c, describe(r), 14, R.color.dim);
            v.button(c, "Edit", false, () -> { if (!store.locked(now())) rule(r); else edit(() -> {}); });
        }
        v.button("Add a blockset", true, () -> rule(null));
        if (store.locked(now())) v.text("While locked you can add blocksets but not change or remove them.", 14, R.color.dim);
    }

    private String describe(Cfg.Rule r) {
        Cfg g = store.cfg();
        StringBuilder s = new StringBuilder(days(r.days)).append(", ").append(time(r.start)).append("–").append(time(r.end));
        Cfg.Place p = g.place(r.place);
        String where = p == null ? "(no place)" : p.name;
        if (r.type == Cfg.Rule.BE_AT) s.append("\nBe at ").append(where).append(", ").append(r.graceMin).append(" min grace");
        if (r.type == Cfg.Rule.STAY_AWAY) s.append("\nStay away from ").append(where).append(", ").append(r.graceMin).append(" min grace");
        if (r.type == Cfg.Rule.ALWAYS) s.append("\nBeeps the whole time");
        if (r.type == Cfg.Rule.CHECK_IN) {
            s.append("\nPress every ").append(r.everyMin).append(" min: ");
            for (int i = 0; i < r.tags.size(); i++) {
                Cfg.Tag t = g.tag(r.tags.get(i));
                s.append(i > 0 ? ", " : "").append(t == null ? "?" : t.name);
            }
        }
        return s.toString();
    }

    private static String days(int m) {
        if (m == 0x7f) return "Every day";
        if (m == 0x1f) return "Weekdays";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((m & 1 << i) != 0) s.append(s.length() > 0 ? " " : "").append(DAYS[i]);
        return s.toString();
    }

    private static String time(int min) { return String.format(Locale.ROOT, "%02d:%02d", min / 60 % 24, min % 60); }

    private void rule(Cfg.Rule old) {
        go(old == null ? "New blockset" : "Edit blockset", this::rules);
        Cfg g = store.cfg();
        Cfg.Rule r = new Cfg.Rule();
        r.id = old == null ? id() : old.id;
        if (old != null) {
            r.name = old.name; r.type = old.type; r.days = old.days; r.start = old.start; r.end = old.end;
            r.place = old.place; r.tags.addAll(old.tags); r.everyMin = old.everyMin; r.graceMin = old.graceMin; r.on = old.on;
        }
        LinearLayout c = v.card();
        EditText name = v.field(c, "Name", r.name, false);
        Button type = v.button(c, "Rule: " + TYPES[r.type], false, () -> {});
        LinearLayout place = section(c), tags = section(c);
        Button where = v.button(place, "", false, () -> {});
        Runnable showPlace = () -> {
            Cfg.Place p = g.place(r.place);
            where.setText("Place: " + (p == null ? "choose" : p.name));
        };
        showPlace.run();
        where.setOnClickListener(x -> {
            if (g.places.isEmpty()) { v.say("Save a place first, on the Places screen."); return; }
            String[] names = new String[g.places.size()];
            for (int i = 0; i < names.length; i++) names[i] = g.places.get(i).name;
            new AlertDialog.Builder(this).setItems(names, (d, i) -> { r.place = g.places.get(i).id; showPlace.run(); }).show();
        });
        EditText grace = v.field(place, "Minutes of grace before it beeps", "" + r.graceMin, true);
        for (Cfg.Tag t : g.tags) {
            v.check(tags, t.name, r.tags.contains(t.id), on -> { r.tags.remove(t.id); if (on) r.tags.add(t.id); });
        }
        if (g.tags.isEmpty()) v.text(tags, "No check-in buttons yet. Add one on the Check-in buttons screen.", 14, R.color.dim);
        EditText every = v.field(tags, "Press each ticked button at least every … minutes", "" + r.everyMin, true);
        Runnable showType = () -> {
            type.setText("Rule: " + TYPES[r.type]);
            Ui.gone(place, r.type != Cfg.Rule.BE_AT && r.type != Cfg.Rule.STAY_AWAY);
            Ui.gone(tags, r.type != Cfg.Rule.CHECK_IN);
        };
        showType.run();
        type.setOnClickListener(x -> new AlertDialog.Builder(this).setItems(TYPES, (d, i) -> { r.type = i; showType.run(); }).show());

        LinearLayout w = v.card();
        v.text(w, "When", 16, R.color.text);
        for (int i = 0; i < 7; i++) {
            int bit = 1 << i;
            v.check(w, DAYS[i], (r.days & bit) != 0, on -> r.days = on ? r.days | bit : r.days & ~bit);
        }
        timeButton(w, "From", r.start, t -> r.start = t);
        timeButton(w, "To", r.end, t -> r.end = t);
        v.text(w, "An end at or before the start runs into the next day. The same time twice means 24 hours.", 13, R.color.dim);
        if (old != null) v.check(w, "On", r.on, on -> r.on = on);

        v.button("Save", true, () -> {
            r.name = name.getText().toString().trim();
            r.graceMin = Ui.number(grace, 0, 240, r.graceMin);
            r.everyMin = Ui.number(every, 1, 1440, r.everyMin);
            if (r.name.isEmpty()) r.name = TYPES[r.type];
            String missing = r.days == 0 ? "Pick at least one day."
                    : (r.type == Cfg.Rule.BE_AT || r.type == Cfg.Rule.STAY_AWAY) && g.place(r.place) == null ? "Choose a place."
                    : r.type == Cfg.Rule.CHECK_IN && r.tags.isEmpty() ? "Tick at least one button." : null;
            if (missing != null) { v.say(missing); return; }
            if (old == null) stricter(() -> g.rules.add(r));
            else if (!edit(() -> g.rules.set(g.rules.indexOf(old), r))) return;
            store.log((old == null ? "Added" : "Changed") + " blockset " + r.name);
            rules();
        });
        if (old != null) v.button("Delete", false, () -> v.ask("Delete " + old.name + "?", null, "Delete", () -> {
            if (edit(() -> g.rules.remove(old))) { store.log("Deleted blockset " + old.name); rules(); }
        }));
    }

    private LinearLayout section(LinearLayout in) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        in.addView(l, Ui.wide());
        return l;
    }

    private interface Minutes { void got(int m); }

    private void timeButton(LinearLayout in, String label, int start, Minutes f) {
        int[] t = {start};
        Button b = v.button(in, label + " " + time(start), false, () -> {});
        b.setOnClickListener(x -> new TimePickerDialog(this, (p, h, m) -> {
            t[0] = h * 60 + m;
            f.got(t[0]);
            b.setText(label + " " + time(t[0]));
        }, t[0] / 60 % 24, t[0] % 60, true).show());
    }

    // ------------------------------------------------------------------------------------ timed lock

    private void lockScreen() {
        go("Lock for a set time", this::home);
        Cfg g = store.cfg();
        long n = now();
        if (g.lockActive(n)) {
            LinearLayout c = v.card();
            v.text(c, "Locked until " + clock(g.lockEnd) + ".", 18, R.color.text);
            v.text(c, g.passwordEndsLock && store.pavlok.isSet() ? "The Pavlok password can end it early."
                    : "It can't be ended early, only by the emergency exit.", 14, R.color.dim);
            EditText more = v.field(c, "Minutes to add", "60", true);
            v.button(c, "Add time", true, () -> {
                int m = Ui.number(more, 1, 7 * 1440, 0);
                if (m == 0) return;
                stricter(() -> g.lockEnd += m * 60_000L);
                store.log("Lock extended by " + m + " min");
                lockScreen();
            });
            return;
        }
        if (g.lockPending(n)) {
            LinearLayout c = v.card();
            v.text(c, "Starts " + clock(g.lockStart) + ", ends " + clock(g.lockEnd) + ".", 18, R.color.text);
            v.button(c, "Cancel this lock", false, () -> {
                if (edit(() -> g.lockStart = g.lockEnd = 0)) lockScreen();
            });
            return;
        }
        LinearLayout c = v.card();
        v.text(c, "Nothing can be loosened until the time is up. Beeping switches on with it.", 15, R.color.dim);
        EditText in = v.field(c, "Start in … minutes", "0", true);
        EditText len = v.field(c, "Lock for … minutes", "60", true);
        boolean[] early = {store.pavlok.isSet()};
        if (store.pavlok.isSet()) v.check(c, "The Pavlok password can end it early", true, on -> early[0] = on);
        v.button("Set the lock", true, () -> {
            int wait = Ui.number(in, 0, 7 * 1440, 0), min = Ui.number(len, 1, 30 * 1440, 0);
            if (min == 0) { v.say("Enter how many minutes to lock for."); return; }
            long s = now() + wait * 60_000L, e = s + min * 60_000L;
            v.ask("Lock from " + clock(s) + " to " + clock(e) + "?", (early[0] ? "The Pavlok password can end it early. "
                    : "Nothing ends it early except the emergency exit. ") + "The exit takes " + g.exitMin + " minutes."
                    + (Guard.owner(this) ? "" : "\n\nSetup from a computer isn't done, so you can still leave the app."),
                    "Lock", () -> {
                        stricter(() -> {
                            g.lockStart = s;
                            g.lockEnd = e;
                            g.passwordEndsLock = early[0];
                            g.enforcing = true;
                        });
                        store.log("Lock set from " + clock(s) + " to " + clock(e));
                        home();
                    });
        });
    }

    // ---------------------------------------------------------------------------------------- places

    private void places() {
        go("Places", this::home);
        Cfg g = store.cfg();
        for (Cfg.Place p : g.places) {
            LinearLayout c = v.card();
            v.text(c, p.name, 18, R.color.text);
            v.text(c, (p.hasGps ? String.format(Locale.ROOT, "%.5f, %.5f, within %d m", p.lat, p.lon, p.radius) : "No GPS position")
                    + "\n" + p.wifi.size() + " Wi-Fi access points", 14, R.color.dim);
            v.button(c, "Delete", false, () -> {
                for (Cfg.Rule r : g.rules) if (r.place.equals(p.id)) { v.say("The blockset " + r.name + " uses it."); return; }
                if (edit(() -> g.places.remove(p))) places();
            });
        }
        LinearLayout c = v.card();
        v.text(c, "Save where you are now", 18, R.color.text);
        TextView here = v.text(c, "", 14, R.color.dim);
        EditText name = v.field(c, "Name", "", false);
        EditText radius = v.field(c, "Radius in metres", "100", true);
        boolean[] wifi = {true};
        v.check(c, "Also recognise it by nearby Wi-Fi (for indoors)", true, on -> wifi[0] = on);
        v.button(c, "Save this place", true, () -> {
            EnforcerService s = EnforcerService.running;
            if (s == null) return;
            Engine.World w = s.world();
            long n = now();
            Cfg.Place p = new Cfg.Place();
            p.id = id();
            p.name = name.getText().toString().trim();
            p.radius = Ui.number(radius, 20, 50_000, 100);
            if (w.hasFix && !w.mock && n - w.fixTime < 2 * Engine.MIN && w.acc <= 100) {
                p.hasGps = true;
                p.lat = w.lat;
                p.lon = w.lon;
            }
            if (wifi[0] && n - w.wifiTime < Engine.WIFI_FRESH) p.wifi.addAll(w.wifi);
            if (p.name.isEmpty()) { v.say("Give the place a name."); return; }
            if (!p.hasGps && p.wifi.isEmpty()) { v.say("No position yet. Wait for one, near a window if it takes long."); return; }
            // A new place changes no blockset by itself, so it's fine while locked.
            stricter(() -> g.places.add(p));
            places();
        });
        LinearLayout t = v.card();
        v.text(t, "Or type a position", 18, R.color.text);
        EditText name2 = v.field(t, "Place name", "", false);
        EditText pos = v.field(t, "Latitude, longitude (from Google Maps)", "", false);
        EditText rad2 = v.field(t, "Radius of it in metres", "150", true);
        v.button(t, "Save typed place", false, () -> {
            String[] xy = pos.getText().toString().split(",");
            Cfg.Place p = new Cfg.Place();
            try {
                p.lat = Double.parseDouble(xy[0].trim());
                p.lon = Double.parseDouble(xy[1].trim());
            } catch (RuntimeException e) {
                v.say("Type it like 48.85837, 2.29448");
                return;
            }
            p.id = id();
            p.name = name2.getText().toString().trim();
            p.hasGps = true;
            p.radius = Ui.number(rad2, 20, 50_000, 150);
            if (p.name.isEmpty() || Math.abs(p.lat) > 90 || Math.abs(p.lon) > 180) { v.say("Check the name and position."); return; }
            stricter(() -> g.places.add(p));
            places();
        });
        live = () -> {
            EnforcerService s = EnforcerService.running;
            if (s == null) return;
            if (s.previewUntil == 0) { s.previewUntil = SystemClock.elapsedRealtime() + 5 * Engine.MIN; s.poke(); }
            Engine.World w = s.world();
            long n = now();
            put(here, (w.hasFix && n - w.fixTime < 2 * Engine.MIN ? "GPS: accurate to " + Math.round(w.acc) + " m"
                    : "GPS: searching") + "\nWi-Fi: " + (n - w.wifiTime < Engine.WIFI_FRESH ? w.wifi.size() + " access points" : "searching"));
        };
    }

    // ----------------------------------------------------------------------------- check-in buttons

    private void tags() {
        go("Check-in buttons", this::home);
        Cfg g = store.cfg();
        v.text("Works with Bluetooth buttons that speak BTHome, such as Shelly BLU Button.", 15, R.color.dim);
        for (Cfg.Tag t : g.tags) {
            LinearLayout c = v.card();
            v.text(c, t.name, 18, R.color.text);
            v.text(c, t.mac + (t.key.isEmpty() ? ", not encrypted (could be copied)" : ", encrypted")
                    + "\nHas to be heard at " + t.minRssi + " dBm or stronger", 14, R.color.dim);
            v.button(c, "Delete", false, () -> {
                for (Cfg.Rule r : g.rules) if (r.tags.contains(t.id)) { v.say("The blockset " + r.name + " uses it."); return; }
                if (edit(() -> g.tags.remove(t))) tags();
            });
        }
        LinearLayout c = v.card();
        v.text(c, "Add a button", 18, R.color.text);
        TextView heard = v.text(c, "Stand where you'd press it, then press it now.", 14, R.color.dim);
        EditText name = v.field(c, "Name", "", false);
        EditText key = v.field(c, "Encryption key (32 letters and digits, optional)", "", false);
        String[] mac = {null};
        int[] rssi = {0};
        boolean[] enc = {false};
        byte[][] last = {null};
        v.button(c, "Save button", true, () -> {
            String k = key.getText().toString().trim();
            byte[] kb = BtHome.hex(k);
            if (mac[0] == null) { v.say("Press the button first."); return; }
            if (g.tagByMac(mac[0]) != null) { v.say("That button is already added."); return; }
            if (name.getText().toString().trim().isEmpty()) { v.say("Give the button a name."); return; }
            if (!k.isEmpty() && (kb == null || kb.length != 16)) { v.say("The key should be 32 characters, 0-9 and a-f."); return; }
            if (enc[0] && k.isEmpty()) { v.say("This button is encrypted, so its key is needed."); return; }
            if (!k.isEmpty() && BtHome.parse(mac[0], last[0], k) == null) { v.say("That key doesn't match the button."); return; }
            Cfg.Tag t = new Cfg.Tag();
            t.id = id();
            t.name = name.getText().toString().trim();
            t.mac = mac[0];
            t.key = k;
            t.minRssi = Cfg.clamp(rssi[0] - 12, -100, -50);
            stricter(() -> g.tags.add(t));
            tags();
        });
        live = () -> {
            EnforcerService s = EnforcerService.running;
            if (s == null || s.enrol != null) return;
            s.enrol = (m, d, r) -> ui.post(() -> {
                // The strongest one heard is the one in your hand.
                if (mac[0] != null && !m.equals(mac[0]) && r < rssi[0]) return;
                mac[0] = m;
                rssi[0] = r;
                enc[0] = d.length > 0 && (d[0] & 1) != 0;
                last[0] = d;
                heard.setText("Heard " + m + " at " + r + " dBm" + (enc[0] ? ", encrypted" : ""));
            });
            s.poke();
        };
    }

    // ----------------------------------------------------------------------------------------- watch

    private BluetoothLeScanner scanner() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        return a == null || !a.isEnabled() ? null : a.getBluetoothLeScanner();
    }

    @SuppressLint("MissingPermission")
    private void watchScreen() {
        go("Watch", this::home);
        Cfg g = store.cfg();
        LinearLayout c = v.card();
        TextView st = v.text(c, "", 16, R.color.text);
        v.button(c, "Test beep", true, () -> {
            EnforcerService s = EnforcerService.running;
            if (s != null) s.run(() -> s.burst(g, "test"));
        });
        v.text(c, "If you hear the phone instead of the watch, the watch isn't connected.", 13, R.color.dim);
        live = () -> put(st, (g.watch.isEmpty() ? "" : g.watchName + " (" + g.watch + ")\n") + watchState());
        live.run();
        if (store.locked(now())) return;
        LinearLayout l = v.card();
        v.text(l, "Choose your Pavlok", 18, R.color.text);
        v.text(l, "Remove the Pavlok app from this and other phones first, or it will hold on to the watch.", 14, R.color.dim);
        BluetoothLeScanner sc = scanner();
        if (sc == null) { v.text(l, "Bluetooth is off.", 14, R.color.bad); return; }
        Map<String, Button> found = new LinkedHashMap<>();
        picking = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                if (n == null) n = d.getName();
                if (n == null || !n.toLowerCase(Locale.ROOT).contains("pavlok") || picking != this) return;
                String name = n, mac = d.getAddress(), label = n + "  " + mac + "  " + r.getRssi() + " dBm";
                if (found.containsKey(mac)) { found.get(mac).setText(label); return; }
                found.put(mac, v.button(l, label, false, () -> {
                    if (edit(() -> { g.watch = mac; g.watchName = name; })) { store.log("Watch set to " + name); watchScreen(); }
                }));
            }
        };
        sc.startScan(null, new android.bluetooth.le.ScanSettings.Builder()
                .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build(), picking);
    }

    // ------------------------------------------------------------------------------------------ apps

    private void apps() {
        go("Block apps and installs", this::home);
        Cfg g = store.cfg();
        String why = appsLockedBy();
        LinearLayout c = v.card();
        v.text(c, g.blockApps ? "Only essential apps work" : "Every app works", 18, R.color.text);
        v.text(c, "Browsers, video, music, photos, camera, games and app stores are blocked all the time, and so is every app "
                + "installed later. The emergency exit doesn't unblock them.", 14, R.color.dim);
        if (!Guard.owner(this)) v.text(c, "Works after the setup from a computer.", 14, R.color.bad);
        if (why != null) v.text(c, why, 14, R.color.dim);
        if (why != null && store.apps.isSet() && !g.lockActive(now()) && store.num(Store.APPS_HELD) <= now()) {
            v.button(c, "Unlock app blocking", true, () ->
                    v.password("App blocking password", "Unlocks app blocking and installs for 10 minutes.", pw -> {
                        String wrong = store.apps.check(pw.toCharArray(), now());
                        if (wrong != null) { v.say(wrong); return; }
                        store.apps.unlock(now());
                        saved();
                        apps();
                    }));
        } else if (why == null && store.apps.isSet()) {
            v.button(c, "Lock app blocking now", true, () -> {
                stricter(() -> { store.apps.relock(); Apps.closeInstalls(store); });
                apps();
            });
        }
        v.button(c, g.blockApps ? "Stop blocking" : "Block all but essential apps", !g.blockApps, () -> {
            if (!g.blockApps) stricter(() -> g.blockApps = true);
            else if (!editApps(() -> g.blockApps = false)) return;
            store.log(g.blockApps ? "App blocking switched on" : "App blocking switched off");
            apps();
        });
        if (g.blockApps) {
            LinearLayout l = v.card();
            v.text(l, "Which apps", 18, R.color.text);
            v.text(l, "Anyone can add an app to block, even while locked. Allowing one needs the password.", 14, R.color.dim);
            v.button(l, "Add an app to block", false, this::addBlocked);
            v.button(l, "See or allow blocked apps", false, this::blockedApps);
            boolean open = Apps.installsOpen(store, now());
            LinearLayout i = v.card();
            v.text(i, open ? "Installing is allowed until " + clock(store.num("installUntil")) : "Installing apps is blocked",
                    18, R.color.text);
            v.text(i, "From app stores, APK files and a computer. While it's allowed, the app stores and the file manager work "
                    + "too. Installing from a computer, updates of Pavlok Guard included, also needs the phone unlocked.",
                    14, R.color.dim);
            if (open) v.button(i, "Block installing now", true, () -> { stricter(() -> Apps.closeInstalls(store)); apps(); });
            else v.button(i, "Allow installing for 10 minutes", false, () -> {
                if (editApps(() -> Apps.openInstalls(store, now()))) apps();
            });
        }
        LinearLayout p = v.card();
        v.text(p, "App blocking password", 18, R.color.text);
        v.text(p, store.apps.isSet() ? "Set. Separate from the Pavlok password." : store.pavlok.isSet()
                ? "Not set, so the Pavlok password covers app blocking too." : "Not set, so anyone can switch blocking off here.",
                14, store.apps.isSet() ? R.color.dim : R.color.bad);
        v.text(p, "There's no way around it. If it's forgotten, only wiping the phone from its recovery mode helps.", 14, R.color.dim);
        v.button(p, store.apps.isSet() ? "Change app blocking password" : "Set app blocking password", false, () ->
                newPassword(store.apps, store.pavlok, "If it's forgotten, the phone has to be wiped to unblock apps.",
                        () -> editApps(() -> {}), this::apps));
        if (store.apps.isSet()) v.button(p, "Remove app blocking password", false, () -> {
            if (editApps(store.apps::clear)) { store.log("App blocking password removed"); apps(); }
        });
    }

    private void addBlocked() {
        go("Add an app to block", this::apps);
        Cfg g = store.cfg();
        v.text("These apps still work. Tap one to block it.", 14, R.color.dim);
        for (Map.Entry<String, String> x : Apps.list(this, false).entrySet()) {
            v.button(x.getValue(), false, () -> v.ask("Block " + x.getValue() + "?", "Allowing it again needs the password.",
                    "Block", () -> {
                        stricter(() -> Apps.allow(g, x.getKey(), false));
                        store.log(x.getValue() + " added to the blocked apps");
                        addBlocked();
                    }));
        }
        v.text("Phone stays, for emergencies. Settings stays because it pairs the watch; it can't be opened while the phone is "
                + "locked.", 14, R.color.dim);
        LinearLayout c = v.card();
        v.text(c, "An app without an icon", 18, R.color.text);
        v.text(c, "For parts of Samsung's software that show content but aren't listed. Blocking the wrong one can break the "
                + "phone, so this needs app blocking unlocked.", 14, R.color.dim);
        EditText name = v.field(c, "Package name", "", false);
        v.button(c, "Block by package name", false, () -> editApps(() -> {
            String pkg = name.getText().toString().trim(), no = Apps.blockByPackage(this, pkg);
            if (no != null) { v.say(no); return; }
            store.log(pkg + " added to the blocked apps");
            addBlocked();
        }));
    }

    private void blockedApps() {
        go("Blocked apps", this::apps);
        Cfg g = store.cfg();
        v.text("Tap one to allow it. That needs app blocking unlocked.", 14, R.color.dim);
        for (Map.Entry<String, String> x : Apps.list(this, true).entrySet()) {
            v.button(x.getValue(), false, () -> v.ask("Allow " + x.getValue() + "?", "It works all the time then, during a lock too.",
                    "Allow", () -> {
                        if (!editApps(() -> Apps.allow(g, x.getKey(), true))) return;
                        store.log(x.getValue() + " allowed");
                        blockedApps();
                    }));
        }
    }

    /** The way to other apps during a lock, when this app is the home screen. */
    private void openApps() {
        go("Open an allowed app", this::home);
        v.text("The phone's Home button brings you back here.", 14, R.color.dim);
        Set<String> show = new LinkedHashSet<>();
        if (Apps.phone(this) != null) show.add(Apps.phone(this));
        show.addAll(Apps.allowed(this));
        if (Apps.installsOpen(store, now())) show.addAll(AppRules.INSTALLERS);
        for (String p : show) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) v.button(Apps.label(getPackageManager(), p), false, () -> {
                try {
                    startActivity(i);
                } catch (ActivityNotFoundException | SecurityException e) {
                    v.say("It can't be opened right now.");
                }
            });
        }
    }

    // -------------------------------------------------------------------------------------- settings

    private void settings() {
        go("Settings", this::home);
        Cfg g = store.cfg();
        LinearLayout c = v.card();
        EditText beeps = v.field(c, "Beeps in a row", "" + g.beeps, true);
        EditText every = v.field(c, "Seconds between rounds", "" + g.everySec, true);
        EditText exit = v.field(c, "Minutes the emergency exit takes", "" + g.exitMin, true);
        EditText miss = v.field(c, "During a timed lock, beep after the watch is unreachable for … minutes", "" + g.missingMin, true);
        boolean[] backup = {g.phoneBackup};
        v.check(c, "Beep from the phone when the watch can't", g.phoneBackup, on -> backup[0] = on);
        v.button(c, "Save", true, () -> {
            if (edit(() -> {
                g.beeps = Ui.number(beeps, 1, 30, g.beeps);
                g.everySec = Ui.number(every, 15, 3600, g.everySec);
                g.exitMin = Ui.number(exit, 1, 240, g.exitMin);
                g.missingMin = Ui.number(miss, 1, 120, g.missingMin);
                g.phoneBackup = backup[0];
            })) settings();
        });
        LinearLayout p = v.card();
        v.text(p, "Pavlok password", 18, R.color.text);
        v.text(p, store.pavlok.isSet() ? "Set. Changes to beeps, blocksets and the lock need it. App blocking has its own." : "Not set. Best typed by someone else, or written down and "
                + "put out of reach: a password you know won't stop you.", 14, R.color.dim);
        v.button(p, store.pavlok.isSet() ? "Change the password" : "Set a password", false, () -> {
            newPassword(store.pavlok, store.apps, "As soon as it's set, the phone locks to this app and the allowed ones.",
                    () -> edit(() -> {}), this::home);
        });
        if (store.pavlok.isSet()) v.button(p, "Remove the password", false, () -> {
            if (edit(store.pavlok::clear)) settings();
        });
        if (Guard.owner(this)) {
            LinearLayout o = v.card();
            v.text(o, "Remove Pavlok Guard", 18, R.color.text);
            v.text(o, "Gives up control of the phone so the app can be uninstalled.", 14, R.color.dim);
            v.button(o, "Give up control", false, () -> v.ask("Give up control of the phone?",
                    "Setting it up again needs a computer.", "Give up", () -> { if (store.locked(now())) edit(() -> {}); else editApps(this::giveUp); }));
        }
    }

    /** Asks for a new password twice. {@code may} is asked before and after, as an unlock can run out in between. */
    private void newPassword(PasswordLock l, PasswordLock other, String note, BooleanSupplier may, Runnable then) {
        if (!may.getAsBoolean()) return;
        v.password("New " + l.name + " password", "At least 6 characters. " + note, a -> v.password("Again", null, b -> {
            if (a.length() < 6) { v.say("Use at least 6 characters."); return; }
            if (!a.equals(b)) { v.say("The two passwords don't match."); return; }
            if (!may.getAsBoolean()) return;
            try {
                if (other.matches(a.toCharArray())) {
                    v.say("That's the " + other.name + " password. Use a different one here.");
                    return;
                }
                l.set(a.toCharArray());
            } catch (GeneralSecurityException e) {
                v.say("Couldn't set it: " + e.getMessage());
                return;
            }
            saved();
            then.run();
        }));
    }

    @SuppressWarnings("deprecation")
    private void giveUp() {
        // Unblocking every app takes a few seconds, too long for the screen to stand still.
        new Thread(() -> {
            store.cfg().blockApps = false;
            EnforcerService.release(this, "Gave up control of the phone");
            store.apps.clear();
            Guard.dpm(this).clearDeviceOwnerApp(getPackageName());
            ui.post(this::home);
        }).start();
    }

    private void logScreen() {
        go("Log", this::home);
        String s = store.log();
        TextView t = v.text(s.isEmpty() ? "Nothing yet" : s, 13, R.color.dim);
        t.setTextIsSelectable(true);
    }
}

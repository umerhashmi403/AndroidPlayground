package app.pavlokguard;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The always-on part: checks the blocksets every few seconds and beeps once a minute while one is broken. */
public class EnforcerService extends Service {
    private static final long TICK = 5_000;
    /** Too hot for the battery, and for skin if the phone is worn against it (burns start at about 44 °C). */
    private static final int HOT_TENTHS = 450;

    static volatile EnforcerService running;

    interface Enrol { void heard(String mac, byte[] data, int rssi); }

    WatchLink watch;
    volatile List<Engine.Broken> broken = Collections.emptyList();
    volatile boolean watchMissing;
    volatile Enrol enrol;
    /** A screen that shows or saves the current position keeps the sensors on until this time (since boot). */
    volatile long previewUntil;

    private HandlerThread thread;
    private Handler h;
    private Store store;
    private Sensors sensors;
    private Siren siren;
    private final Engine engine = new Engine();
    private PowerManager.WakeLock wake;
    private long lastBurst, lastBattery;
    private String shown = "";

    static void start(Context c) { c.startForegroundService(new Intent(c, EnforcerService.class)); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        store = Store.get(this);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("status", "Status", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, notification("Starting"));
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PavlokGuard:enforcer");
        wake.acquire();
        thread = new HandlerThread("enforcer");
        thread.start();
        h = new Handler(thread.getLooper());
        siren = new Siren(this, h);
        sensors = new Sensors(this, h, store, this::onPress);
        loadPresses();
        watch = new WatchLink(this, h, store);
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f, null, h);
        running = this;
        store.log("Started");
        h.post(tick);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(1, notification(shown.isEmpty() ? "Starting" : shown));
        alarm();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = null;
        unregisterReceiver(packages);
        h.post(() -> { watch.close(); sensors.close(); siren.stop(); thread.quitSafely(); });
        wake.release();
        super.onDestroy();
    }

    /** A newly installed app is blocked at once. */
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Apps.lookAgain();
            Apps.sync(c, store.locked(System.currentTimeMillis()));
        }
    };

    /** Android can kill any service; this alarm starts it again. */
    private void alarm() {
        PendingIntent p = PendingIntent.getBroadcast(this, 0, new Intent(this, BootReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 2 * 60_000, p);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            h.postDelayed(this, TICK);
            check();
        }
    };

    /** Runs a check now instead of at the next tick, e.g. after a setting changed. */
    void poke() { h.post(tick); }

    void run(Runnable r) { h.post(r); }

    private void check() {
        long now = System.currentTimeMillis(), up = SystemClock.elapsedRealtime();
        Cfg cfg = store.cfg();
        store.tidy(now);
        long exitAt = store.num("exitAt");
        if (exitAt > 0 && now >= exitAt) {
            release(this, "Emergency exit finished: the phone is unlocked and beeping is off. App blocking stays");
        }
        checkHeat(cfg, now);
        boolean locked = store.locked(now);
        Guard.sync(this, locked);
        Apps.sync(this, locked);
        PairHelper.ensureOn(this);
        if (locked && Guard.owner(this) && !Guard.inLockTask(this)) MainActivity.show(this);

        watch.tick();
        if (watch.state() == WatchLink.State.OFF) sensors.bluetoothOff();
        if (watch.ready() && up - lastBattery > 10 * 60_000) { lastBattery = up; watch.readBattery(); }

        ZoneId zone = ZoneId.systemDefault();
        boolean preview = up < previewUntil;
        sensors.want(preview || cfg.enforcing && Engine.needs(cfg, now, zone, 10, Cfg.Rule.BE_AT, Cfg.Rule.STAY_AWAY),
                enrol != null || cfg.enforcing && Engine.needs(cfg, now, zone, 1, Cfg.Rule.CHECK_IN));

        if (!cfg.enforcing) {
            engine.since.clear();
            broken = Collections.emptyList();
            watchMissing = false;
            show("Beeping is off");
            return;
        }
        Engine.World w = sensors.world;
        w.now = now;
        w.zone = zone;
        broken = Collections.unmodifiableList(new ArrayList<>(engine.evaluate(cfg, w)));
        watchMissing = cfg.lockActive(now) && watch.lostAt() > 0 && now - watch.lostAt() > cfg.missingMin * 60_000L;
        String why = null;
        for (Engine.Broken b : broken) if (b.beeping()) { why = b.rule.name + ": " + b.why; break; }
        if (why == null && watchMissing) why = "the watch is out of reach";
        show(why != null ? "Beeping: " + why : broken.isEmpty() ? "All good" : "Warning: " + broken.get(0).why);
        // Timed since boot, so changing the clock can't hold the beeps back.
        if (why != null && (up - lastBurst >= cfg.everySec * 1000L - 500 || lastBurst == 0)) {
            lastBurst = up;
            burst(cfg, why);
        }
    }

    /** One round of beeps: on the watch, or on the phone if the watch didn't take them. */
    void burst(Cfg cfg, String why) {
        watch.beep(cfg, ok -> {
            store.log((ok ? "Watch beeped: " : cfg.phoneBackup ? "Phone beeped (watch not reachable): "
                    : "No beep (watch not reachable): ") + why);
            if (!ok && cfg.phoneBackup) siren.beep(cfg.beeps, cfg.onMs, cfg.offMs);
        });
    }

    private void checkHeat(Cfg cfg, long now) {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int t = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        if (t >= HOT_TENTHS && (cfg.enforcing || store.locked(now))) {
            release(this, "Released: the phone is at " + t / 10 + " °C. Take it off and let it cool");
        }
    }

    /**
     * Ends the phone lock, removes the Pavlok password and stops the beeps. Blocksets are kept. Deliberately leaves app
     * blocking alone: only its own password undoes that.
     */
    static void release(Context c, String why) {
        Store s = Store.get(c);
        Cfg cfg = s.cfg();
        s.holdApps(System.currentTimeMillis());
        cfg.enforcing = false;
        cfg.lockStart = cfg.lockEnd = 0;
        s.save();
        s.pavlok.clear();
        s.num("exitAt", 0);
        s.log(why);
        Guard.sync(c, false);
        Apps.apply(c);
    }

    // ---- check-in buttons ----

    private void onPress(String mac, byte[] data, int rssi) {
        Enrol e = enrol;
        if (e != null) e.heard(mac, data, rssi);
        Cfg.Tag t = store.cfg().tagByMac(mac);
        if (t == null) return;
        BtHome.Press p = BtHome.parse(mac, data, t.key);
        if (p == null || !p.pressed) return;
        if (!t.key.isEmpty()) {
            // Encrypted buttons count up with every advert; anything not newer is a repeat or a recording.
            if (!p.encrypted || p.counter <= store.num("ctr-" + t.id)) return;
            store.num("ctr-" + t.id, p.counter);
        }
        Long last = sensors.world.presses.get(t.id);
        long now = System.currentTimeMillis();
        if (last != null && now >= last && now - last < 5_000) return;
        if (rssi < t.minRssi) {
            store.log("Press of " + t.name + " ignored: too far away (" + rssi + " dBm, needs " + t.minRssi + ")");
            return;
        }
        sensors.world.presses.put(t.id, now);
        store.num("press-" + t.id, now);
        store.log("Checked in at " + t.name + " (" + rssi + " dBm)");
        poke();
    }

    private void loadPresses() {
        long now = System.currentTimeMillis();
        for (Cfg.Tag t : store.cfg().tags) {
            long at = store.num("press-" + t.id);
            if (at > 0 && at <= now) sensors.world.presses.put(t.id, at);
        }
    }

    Engine.World world() { return sensors.world; }

    // ---- notification ----

    private void show(String s) {
        if (s.equals(shown)) return;
        shown = s;
        getSystemService(NotificationManager.class).notify(1, notification(s));
    }

    private Notification notification(String s) {
        return new Notification.Builder(this, "status").setSmallIcon(R.drawable.ic_stat).setContentTitle("Pavlok Guard")
                .setContentText(s).setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build();
    }
}

package app.pavlokguard;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.SystemClock;

import java.util.Collections;

/**
 * Keeps the phone connected to one Pavlok, and pairs with it again by itself when the pairing is lost.
 *
 * Holding the watch's button makes it drop the connection and forget its half of the pairing keys. Android keeps
 * its own half and would fail to connect forever, so when a paired watch keeps refusing the encrypted link this
 * class throws the phone's half away too, looks for the watch and pairs from scratch.
 *
 * Everything runs on one handler thread.
 */
@SuppressLint("MissingPermission")
final class WatchLink {
    interface Done { void done(boolean ok); }

    enum State { OFF, WAITING, SCANNING, CONNECTING, PAIRING, READY }

    private static final long CONNECT_MS = 15_000, PAIR_MS = 40_000, SCAN_MS = 25_000, WRITE_MS = 8_000;
    private static final int REFUSALS_BEFORE_REPAIR = 2, UNREACHED_BEFORE_REPAIR = 3, PAIR_FAILS_BEFORE_UNPAIRED = 3;

    private final Context ctx;
    private final Handler h;
    private final Store store;
    private final BluetoothAdapter adapter;

    private volatile State state = State.WAITING;
    private volatile int battery = -1;
    private volatile long readyAt, lostAt;
    private long stateAt, nextTry;
    private String address = "";
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic beep;
    private boolean linkUp, mustScan, unpairedOk;
    /** The watch has taken a beep on this connection, so its half of the pairing is known to be good. */
    private boolean proven;
    /** Signal strength in the scan just before this connection attempt; 0 when there wasn't one. */
    private int seenRssi;
    private int refusals, unreached, pairFails, tries;
    private Done pending;
    private int left, inFlight;
    private Cfg burst;

    WatchLink(Context ctx, Handler h, Store store) {
        this.ctx = ctx;
        this.h = h;
        this.store = store;
        adapter = ((BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
        lostAt = System.currentTimeMillis();
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        ctx.registerReceiver(receiver, f, null, h);
    }

    State state() { return state; }
    boolean ready() { return state == State.READY; }
    int battery() { return battery; }
    /** When the watch was last lost, or 0 while it's connected. */
    long lostAt() { return ready() ? 0 : lostAt; }
    boolean pairing() { return state == State.PAIRING; }

    void close() {
        try { ctx.unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
        stopScan();
        drop();
    }

    /** Called every few seconds. Moves things along; does nothing while all is well. */
    @SuppressWarnings("deprecation") // enable() still works for an app targeting Android 11.
    void tick() {
        if (adapter == null) { set(State.OFF); return; }
        String want = store.cfg().watch;
        if (!want.equals(address)) {
            address = want;
            drop();
            refusals = unreached = pairFails = tries = 0;
            mustScan = unpairedOk = false;
            nextTry = 0;
            set(State.WAITING);
        }
        if (!adapter.isEnabled()) {
            if (state != State.OFF) { drop(); set(State.OFF); store.log("Bluetooth is off; switching it on"); }
            adapter.enable();
            return;
        }
        if (address.isEmpty()) return;
        long now = SystemClock.elapsedRealtime(), in = now - stateAt;
        switch (state) {
            case OFF: set(State.WAITING); nextTry = now + 1000; break;
            case WAITING: if (now >= nextTry) begin(); break;
            case SCANNING: if (in > SCAN_MS) { stopScan(); retry("watch not found nearby"); } break;
            case CONNECTING: if (in > CONNECT_MS) noLink("connecting timed out"); break;
            case PAIRING: if (in > PAIR_MS) pairFailed("timed out"); break;
            case READY:
        }
    }

    // ---- connecting ----

    private void begin() {
        tries++;
        BluetoothDevice d = adapter.getRemoteDevice(address);
        // An unpaired watch must be seen in a scan first, or Android doesn't know its kind of address.
        if (d.getBondState() == BluetoothDevice.BOND_BONDED && !mustScan) { seenRssi = 0; connect(d); }
        else scan();
    }

    private void scan() {
        BluetoothLeScanner s = adapter.getBluetoothLeScanner();
        if (s == null) { retry("no scanner"); return; }
        set(State.SCANNING);
        s.startScan(Collections.singletonList(new ScanFilter.Builder().setDeviceAddress(address).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanner);
    }

    private void stopScan() {
        BluetoothLeScanner s = adapter == null ? null : adapter.getBluetoothLeScanner();
        if (s != null) try { s.stopScan(scanner); } catch (IllegalStateException ignored) { }
    }

    private final ScanCallback scanner = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            h.post(() -> {
                if (state != State.SCANNING) return;
                stopScan();
                mustScan = false;
                seenRssi = r.getRssi();
                if (tries <= 3) store.log("Watch seen (" + seenRssi + " dBm)");
                connect(r.getDevice());
            });
        }
        @Override public void onScanFailed(int code) {
            h.post(() -> { if (state == State.SCANNING) retry("scan failed (" + code + ")"); });
        }
    };

    private void connect(BluetoothDevice d) {
        set(State.CONNECTING);
        linkUp = false;
        gatt = d.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h);
        proven = false;
        if (gatt == null) retry("connectGatt failed");
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int now) {
            if (g != gatt) { g.close(); return; }
            if (now == BluetoothProfile.STATE_CONNECTED) {
                linkUp = true;
                // With a paired watch Android encrypts first; asking for services in the middle of that can fail.
                h.postDelayed(() -> {
                    if (g == gatt && state == State.CONNECTING && !g.discoverServices()) retry("no service discovery");
                }, 800);
            } else {
                lost(status);
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (g != gatt || state != State.CONNECTING) return;
            BluetoothGattService s = g.getService(Beep.SERVICE);
            beep = s == null ? null : s.getCharacteristic(Beep.BEEP);
            if (status != BluetoothGatt.GATT_SUCCESS || beep == null) {
                mustScan = true;
                retry("the watch didn't list its beep control (" + status + ")");
                return;
            }
            if (g.getDevice().getBondState() == BluetoothDevice.BOND_BONDED || unpairedOk) up();
            else pair(g.getDevice());
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (g != gatt || c != beep || pending == null) return;
            h.removeCallbacks(writeTimeout);
            if (status == BluetoothGatt.GATT_SUCCESS) {
                refusals = 0;
                proven = true;
                left -= inFlight;
                if (left <= 0) { finish(true); return; }
                h.postDelayed(WatchLink.this::writeNext, (long) inFlight * (burst.onMs + burst.offMs) + 500);
            } else {
                store.log("The watch refused a beep (" + status + ")");
                finish(false);
                if (authError(status)) repair("beep refused");
                else retry("beep refused");
            }
        }

        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (g == gatt && status == BluetoothGatt.GATT_SUCCESS && Beep.BATTERY.equals(c.getUuid())) {
                Integer v = c.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                if (v != null) battery = v;
            }
        }
    };

    private void up() {
        if (beep == null) { // The watch asked to pair before its services were read.
            set(State.CONNECTING);
            if (gatt == null || !gatt.discoverServices()) retry("no service discovery");
            return;
        }
        set(State.READY);
        readyAt = SystemClock.elapsedRealtime();
        tries = unreached = pairFails = 0;
        store.log("Watch connected");
        readBattery();
    }

    void readBattery() {
        if (!ready() || pending != null) return;
        BluetoothGattService s = gatt.getService(java.util.UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"));
        BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(Beep.BATTERY);
        if (c != null) gatt.readCharacteristic(c);
    }

    private void lost(int status) {
        State was = state;
        long up = SystemClock.elapsedRealtime() - readyAt;
        boolean bonded = adapter.getRemoteDevice(address).getBondState() == BluetoothDevice.BOND_BONDED;
        boolean wasUp = linkUp;
        if (was == State.READY) store.log("Watch disconnected (" + status + ")");
        if (was == State.PAIRING) { pairFailed("the watch hung up (" + status + ")"); return; }
        // A watch that forgot its keys accepts the connection, then drops it when Android starts encryption.
        if (bonded && wasUp && (was == State.CONNECTING || up < 5000)) refusals++;
        if (bonded && (authError(status) || refusals >= REFUSALS_BEFORE_REPAIR)) {
            repair("status " + status);
            return;
        }
        if (was == State.CONNECTING && !wasUp) noLink("no connection (" + status + ")");
        else retry(was == State.READY ? null : "disconnected (" + status + ")");
    }

    /**
     * The connection never came up. If the watch is plainly there and still can't be reached time after time, the
     * phone's idea of it is out of date, so start over with a new pairing.
     */
    private void noLink(String why) {
        mustScan = true;
        boolean bonded = adapter.getRemoteDevice(address).getBondState() == BluetoothDevice.BOND_BONDED;
        if (bonded && seenRssi != 0 && seenRssi > -85 && ++unreached >= UNREACHED_BEFORE_REPAIR) repair(why);
        else retry(why);
    }

    private static boolean authError(int status) {
        // Insufficient authentication / encryption, key missing, authentication failure, MIC failure.
        return status == 5 || status == 6 || status == 15 || status == 0x3d || status == 0x89;
    }

    private void retry(String why) {
        drop();
        set(State.WAITING);
        long wait = Math.min(30_000, 1000L << Math.min(5, tries));
        nextTry = SystemClock.elapsedRealtime() + (why == null ? 500 : wait);
        if (why != null && (tries <= 3 || tries % 20 == 0)) store.log("Watch: " + why + "; trying again");
        h.postDelayed(this::tick, why == null ? 600 : wait + 50);
    }

    private void drop() {
        h.removeCallbacks(writeTimeout);
        if (gatt != null) {
            BluetoothGatt g = gatt;
            gatt = null;
            g.disconnect();
            g.close();
        }
        beep = null;
        linkUp = false;
        if (pending != null) finish(false);
    }

    private void set(State s) {
        if (state == State.READY && s != State.READY) lostAt = System.currentTimeMillis();
        state = s;
        stateAt = SystemClock.elapsedRealtime();
    }

    // ---- pairing ----

    /** The watch no longer knows this phone: forget the phone's half as well, then find it and pair again. */
    private void repair(String why) {
        store.log("The watch's pairing was reset (" + why + "); pairing again");
        BluetoothDevice d = adapter.getRemoteDevice(address);
        drop();
        refusals = unreached = tries = 0;
        mustScan = true;
        try {
            BluetoothDevice.class.getMethod("removeBond").invoke(d);
        } catch (ReflectiveOperationException e) {
            store.log("Couldn't forget the old pairing: " + e);
        }
        set(State.WAITING);
        nextTry = SystemClock.elapsedRealtime() + 1500;
        h.postDelayed(this::tick, 1600);
    }

    private void pair(BluetoothDevice d) {
        set(State.PAIRING);
        store.log("Pairing with the watch");
        Guard.allowPairingDialog(ctx, true);
        askInWindow();
        if (d.getBondState() != BluetoothDevice.BOND_BONDING && !d.createBond()) pairFailed("createBond refused");
    }

    /** Android asks about pairing in a window, not just a notification, for a minute after a device search. */
    private void askInWindow() {
        adapter.startDiscovery();
        adapter.cancelDiscovery();
    }

    private void pairFailed(String why) {
        Guard.allowPairingDialog(ctx, false);
        pairFails++;
        if (pairFails >= PAIR_FAILS_BEFORE_UNPAIRED && !unpairedOk) {
            store.log("Pairing keeps failing; trying the watch without it");
            unpairedOk = true;
        } else if (unpairedOk) {
            unpairedOk = false;
        }
        mustScan = true;
        retry("pairing failed: " + why);
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) { tick(); return; }
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d == null || !d.getAddress().equalsIgnoreCase(address)) return;
            if (BluetoothDevice.ACTION_PAIRING_REQUEST.equals(i.getAction())) {
                if (state == State.READY) {
                    // The watch forgot this phone but let it connect, and Android noticed when a beep was sent. That
                    // beep waits inside Android and goes out once they're paired.
                    store.log("The watch's pairing was reset; pairing again");
                    h.removeCallbacks(writeTimeout);
                }
                if (state == State.CONNECTING || state == State.READY) set(State.PAIRING);
                Guard.allowPairingDialog(ctx, true);
                // Only system apps may answer yes here, so this normally fails and PairHelper presses the button.
                try { d.setPairingConfirmation(true); } catch (SecurityException ignored) { }
                return;
            }
            int now = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0);
            int was = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, 0);
            if (now == BluetoothDevice.BOND_NONE && was == BluetoothDevice.BOND_BONDED
                    && (state == State.READY || state == State.CONNECTING)) {
                store.log("Android dropped the pairing; pairing again");
                mustScan = true;
                retry(null);
                return;
            }
            if (state != State.PAIRING) return;
            if (now == BluetoothDevice.BOND_BONDED) {
                Guard.allowPairingDialog(ctx, false);
                store.log("Paired with the watch");
                unpairedOk = false;
                up();
                if (pending != null) h.postDelayed(writeTimeout, WRITE_MS);
            } else if (now == BluetoothDevice.BOND_NONE && was == BluetoothDevice.BOND_BONDING) {
                pairFailed("refused");
            }
        }
    };

    // ---- beeping ----

    /** Beeps {@code cfg.beeps} times. {@code done} hears whether the watch took every message. */
    void beep(Cfg cfg, Done done) {
        if (!ready() || pending != null) { done.done(false); return; }
        pending = done;
        burst = cfg;
        left = cfg.beeps;
        if (proven) { writeNext(); return; }
        // The first beep on a connection is where a reset watch shows itself, so be ready to answer the question.
        askInWindow();
        h.postDelayed(this::writeNext, 500);
    }

    @SuppressWarnings("deprecation") // The replacement needs Android 13.
    private void writeNext() {
        if (pending == null || gatt == null || beep == null) return;
        inFlight = Math.min(left, Beep.MAX_PER_WRITE);
        beep.setValue(Beep.packet(inFlight, burst.level, burst.onMs, burst.offMs));
        beep.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        h.postDelayed(writeTimeout, WRITE_MS);
        if (!gatt.writeCharacteristic(beep)) {
            h.removeCallbacks(writeTimeout);
            // Usually the battery read is still in the air. One more go, then give up.
            h.postDelayed(() -> {
                if (pending == null || gatt == null) return;
                h.postDelayed(writeTimeout, WRITE_MS);
                if (!gatt.writeCharacteristic(beep)) { finish(false); retry("couldn't send"); }
            }, 700);
        }
    }

    private final Runnable writeTimeout = () -> { finish(false); retry("the watch didn't answer"); };

    private void finish(boolean ok) {
        h.removeCallbacks(writeTimeout);
        Done d = pending;
        pending = null;
        if (d != null) d.done(ok);
    }
}

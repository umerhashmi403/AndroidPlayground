package app.pavlokguard;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.ParcelUuid;
import android.os.SystemClock;

import java.util.Collections;

/** Location, Wi-Fi and check-in buttons. Each is only switched on while a blockset (or a screen) needs it. */
@SuppressLint("MissingPermission")
final class Sensors {
    interface Presses { void onPress(String mac, byte[] data, int rssi); }

    static final ParcelUuid BTHOME = ParcelUuid.fromString(BtHome.UUID16);
    /** Android quietly stops reporting a scan that has run for 30 minutes, so restart it well before. */
    private static final long SCAN_RESTART = 10 * 60_000L;

    private final Context ctx;
    private final Handler h;
    private final Store store;
    private final Presses presses;
    final Engine.World world = new Engine.World();
    private final LocationManager lm;
    private final WifiManager wifi;
    private boolean locating, scanning;
    private long scanAt, wifiAt;

    Sensors(Context c, Handler h, Store store, Presses p) {
        ctx = c;
        this.h = h;
        this.store = store;
        presses = p;
        lm = c.getSystemService(LocationManager.class);
        wifi = c.getApplicationContext().getSystemService(WifiManager.class);
    }

    void want(boolean location, boolean buttons) {
        if (location != locating) {
            locating = location;
            if (location) {
                for (String p : new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                    try {
                        if (lm.getAllProviders().contains(p)) {
                            lm.requestLocationUpdates(p, 20_000, 0, listener, h.getLooper());
                        }
                    } catch (SecurityException e) {
                        store.log("Location isn't allowed: " + e.getMessage());
                    }
                }
            } else {
                lm.removeUpdates(listener);
            }
        }
        long now = SystemClock.elapsedRealtime();
        if (location) readWifi(now);
        if (scanning && (!buttons || now - scanAt > SCAN_RESTART)) stopScan();
        if (buttons && !scanning) startScan(now);
    }

    void close() {
        lm.removeUpdates(listener);
        stopScan();
    }

    void bluetoothOff() { scanning = false; }

    @SuppressWarnings("deprecation") // startScan() has no replacement for this.
    private void readWifi(long now) {
        if (now - wifiAt < 60_000 && wifiAt != 0) return;
        wifiAt = now;
        try {
            wifi.startScan();
            long newest = 0;
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (android.net.wifi.ScanResult r : wifi.getScanResults()) {
                long age = now - r.timestamp / 1000;
                if (age > Engine.WIFI_FRESH) continue;
                seen.add(r.BSSID);
                newest = Math.max(newest, System.currentTimeMillis() - Math.max(0, age));
            }
            if (newest > 0) {
                world.wifi.clear();
                world.wifi.addAll(seen);
                world.wifiTime = newest;
            }
        } catch (SecurityException e) {
            store.log("Wi-Fi scanning isn't allowed: " + e.getMessage());
        }
    }

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            long t = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000;
            // A rough network fix doesn't replace a good GPS one that's still recent.
            if (world.hasFix && !world.mock && l.getAccuracy() > 2 * world.acc && t - world.fixTime < 60_000) return;
            world.hasFix = true;
            world.mock = l.isFromMockProvider();
            world.lat = l.getLatitude();
            world.lon = l.getLongitude();
            world.acc = l.getAccuracy();
            world.fixTime = t;
        }
        @Override public void onProviderDisabled(String p) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onStatusChanged(String p, int s, android.os.Bundle b) {}
    };

    private void startScan(long now) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        BluetoothLeScanner s = a == null || !a.isEnabled() ? null : a.getBluetoothLeScanner();
        if (s == null) return;
        // The filter matters: Android stops unfiltered scans when the screen goes off.
        s.startScan(Collections.singletonList(new ScanFilter.Builder().setServiceData(BTHOME, new byte[0]).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        scanning = true;
        scanAt = now;
    }

    private void stopScan() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        BluetoothLeScanner s = a == null || !a.isEnabled() ? null : a.getBluetoothLeScanner();
        if (s != null && scanning) s.stopScan(scan);
        scanning = false;
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            ScanRecord rec = r.getScanRecord();
            byte[] d = rec == null ? null : rec.getServiceData(BTHOME);
            if (d != null) h.post(() -> presses.onPress(r.getDevice().getAddress(), d, r.getRssi()));
        }
        @Override public void onScanFailed(int code) {
            h.post(() -> { scanning = false; store.log("Button scan failed (" + code + ")"); });
        }
    };
}

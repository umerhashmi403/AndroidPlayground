package app.pavlokguard;

import java.util.UUID;

/**
 * The Pavlok 2/3 Bluetooth messages this app uses: beep, and nothing stronger.
 * Layout from https://buttplug.io/stpihkal/protocols/pavlok/ and https://github.com/ayancey/pypav2.
 */
final class Beep {
    static final UUID SERVICE = UUID.fromString("156e1000-a300-4fea-897b-86f698d74461");
    static final UUID BEEP = UUID.fromString("00001002-0000-1000-8000-00805f9b34fb");
    static final UUID BATTERY = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");

    /** pypav2 found the watch misbehaves above 7 repeats in one message, so bursts are split up. */
    static final int MAX_PER_WRITE = 5;

    private Beep() {}

    static byte[] packet(int count, int level, int onMs, int offMs) {
        if (count < 1 || count > 7) throw new IllegalArgumentException("count " + count);
        return new byte[] {(byte) (0x80 | count), 0x0c, (byte) Math.max(0, Math.min(100, level)),
                timeCode(onMs), timeCode(offMs)};
    }

    /** The watch's one-byte duration code: two range bits, then steps within the range. */
    static byte timeCode(long ms) {
        if (ms > 10000) return 62;
        // Each range has 16 steps. Times past a range's last step round up to the start of the next range.
        if (ms >= 2600) return (byte) ((Math.max(0, ms - 3000) / 500) | 48);
        if (ms >= 1000) return (byte) (((ms - 1000) / 100) | 32);
        if (ms >= 160) return (byte) ((Math.max(0, ms - 200) / 50) | 16);
        return (byte) Math.max(0, ms / 10);
    }
}

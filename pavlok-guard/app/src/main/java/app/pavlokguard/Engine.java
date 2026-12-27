package app.pavlokguard;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decides which blocksets are being broken right now. Pure logic: time and sensors come in as {@link World}. */
final class Engine {
    static final long MIN = 60_000L;
    static final long FIX_FRESH = 10 * MIN, WIFI_FRESH = 5 * MIN;
    /** Losing the location signal gets at least this long before it counts, so a tunnel or a cold GPS doesn't beep. */
    static final int UNKNOWN_GRACE_MIN = 10;

    static final class World {
        long now;
        ZoneId zone = ZoneId.systemDefault();
        boolean hasFix, mock;
        double lat, lon;
        float acc;
        long fixTime;
        final Set<String> wifi = new HashSet<>();
        long wifiTime;
        /** Tag id to the time of its last accepted press. */
        final Map<String, Long> presses = new HashMap<>();
    }

    static final class Broken {
        final Cfg.Rule rule;
        final String why;
        /** Zero once the grace has run out and the rule beeps; otherwise when it will. */
        final long beepsAt;
        Broken(Cfg.Rule rule, String why, long beepsAt) { this.rule = rule; this.why = why; this.beepsAt = beepsAt; }
        boolean beeping() { return beepsAt == 0; }
    }

    /** Rule id to when it was first seen broken in this stretch. */
    final Map<String, Long> since = new HashMap<>();

    /** Start of the window the rule is in at {@code now}, or -1 when it isn't in one. */
    static long windowStart(Cfg.Rule r, long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        for (int back = 0; back <= 1; back++) {
            LocalDate d = today.minusDays(back);
            if ((r.days & bit(d.getDayOfWeek())) == 0) continue;
            long s = at(d, r.start, zone);
            long e = at(r.end > r.start ? d : d.plusDays(1), r.end, zone);
            if (s <= now && now < e) return s;
        }
        return -1;
    }

    static int bit(DayOfWeek d) { return 1 << (d.getValue() - 1); }

    private static long at(LocalDate d, int minutes, ZoneId zone) {
        if (minutes >= 1440) { d = d.plusDays(minutes / 1440); minutes %= 1440; }
        return ZonedDateTime.of(d, java.time.LocalTime.of(minutes / 60, minutes % 60), zone)
                .toInstant().toEpochMilli();
    }

    /** TRUE: at the place. FALSE: somewhere else. null: can't tell. */
    static Boolean at(Cfg.Place p, World w) {
        if (!p.wifi.isEmpty() && w.now - w.wifiTime <= WIFI_FRESH) {
            int seen = 0;
            for (String b : p.wifi) if (w.wifi.contains(b)) seen++;
            if (seen >= Math.min(2, p.wifi.size())) return true;
        }
        if (!p.hasGps || !w.hasFix || w.mock || w.now - w.fixTime > FIX_FRESH || w.acc > 300) return null;
        // The accuracy circle counts in the wearer's favour, up to 100 m.
        return metres(p.lat, p.lon, w.lat, w.lon) <= p.radius + Math.min(w.acc, 100f);
    }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * 6371000 * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** When the rule's next check-in is due (the earliest over its buttons), or -1 outside its window. */
    static long nextDue(Cfg.Rule r, World w) {
        long start = windowStart(r, w.now, w.zone);
        if (start < 0) return -1;
        long due = Long.MAX_VALUE;
        for (String t : r.tags) {
            Long last = w.presses.get(t);
            due = Math.min(due, Math.max(start, last == null ? 0 : last) + r.everyMin * MIN);
        }
        return due == Long.MAX_VALUE ? -1 : due;
    }

    List<Broken> evaluate(Cfg cfg, World w) {
        List<Broken> out = new ArrayList<>();
        Set<String> bad = new HashSet<>();
        for (Cfg.Rule r : cfg.rules) {
            if (!r.on) continue;
            long start = windowStart(r, w.now, w.zone);
            if (start < 0) continue;
            String why = null;
            int grace = 0;
            switch (r.type) {
                case Cfg.Rule.ALWAYS:
                    why = "beeps for the whole window";
                    break;
                case Cfg.Rule.CHECK_IN:
                    for (String t : r.tags) {
                        Cfg.Tag tag = cfg.tag(t);
                        if (tag == null) continue;
                        Long last = w.presses.get(t);
                        if (w.now >= Math.max(start, last == null ? 0 : last) + r.everyMin * MIN) {
                            why = "press " + tag.name;
                            break;
                        }
                    }
                    break;
                default:
                    Cfg.Place p = cfg.place(r.place);
                    if (p == null) break;
                    Boolean at = at(p, w);
                    grace = r.graceMin;
                    if (at == null) {
                        why = w.mock ? "the location is faked" : "can't tell where you are";
                        if (!w.mock) grace = Math.max(grace, UNKNOWN_GRACE_MIN);
                    } else if (at != (r.type == Cfg.Rule.BE_AT)) {
                        why = r.type == Cfg.Rule.BE_AT ? "you're not at " + p.name : "you're at " + p.name;
                    }
            }
            if (why == null) continue;
            bad.add(r.id);
            Long first = since.get(r.id);
            if (first == null || first < start || first > w.now) since.put(r.id, first = w.now);
            long beepsAt = first + grace * MIN;
            out.add(new Broken(r, why, w.now >= beepsAt ? 0 : beepsAt));
        }
        since.keySet().retainAll(bad);
        return out;
    }

    /** Whether any place rule is running or starts within {@code aheadMin}, i.e. whether GPS should be on. */
    static boolean needs(Cfg cfg, long now, ZoneId zone, int aheadMin, int... types) {
        for (Cfg.Rule r : cfg.rules) {
            boolean match = false;
            for (int t : types) match |= r.type == t;
            if (r.on && match && (windowStart(r, now, zone) >= 0
                    || windowStart(r, now + aheadMin * MIN, zone) >= 0)) return true;
        }
        return false;
    }
}

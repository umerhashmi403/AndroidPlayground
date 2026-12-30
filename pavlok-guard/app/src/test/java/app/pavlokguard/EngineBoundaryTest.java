package app.pavlokguard;

import static org.junit.Assert.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.Test;

public class EngineBoundaryTest {
    private static final ZoneId CENTRAL = ZoneId.of("America/Chicago");

    @Test public void everyWeekdayMaskAcrossSundayAndMonday() {
        Cfg.Rule r = new Cfg.Rule();
        r.start = 23 * 60;
        r.end = 60;
        long monday = LocalDate.of(2026, 12, 28).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        for (int mask = 0; mask < 128; mask++) {
            r.days = mask;
            for (int day = 0; day < 7; day++) {
                long start = monday + (day * 1440 + r.start) * Engine.MIN;
                long end = start + 120 * Engine.MIN;
                long expected = (mask & (1 << day)) != 0 ? start : -1;
                String detail = "mask=" + mask + " starting day=" + day;
                assertEquals(detail, -1, Engine.windowStart(r, start - 1, ZoneOffset.UTC));
                assertEquals(detail, expected, Engine.windowStart(r, start, ZoneOffset.UTC));
                assertEquals(detail, expected, Engine.windowStart(r, end - 1, ZoneOffset.UTC));
                assertEquals(detail, -1, Engine.windowStart(r, end, ZoneOffset.UTC));
            }
        }
    }

    @Test public void checkInsUseElapsedTimeAcrossBothClockChanges() {
        Cfg.Rule r = new Cfg.Rule();
        r.start = 0;
        r.end = 4 * 60;
        r.type = Cfg.Rule.CHECK_IN;
        r.tags.add("door");
        r.everyMin = 60;
        Engine.World w = new Engine.World();
        w.zone = CENTRAL;
        for (String at : new String[] {"2026-03-08T07:30:00Z", "2026-11-01T06:30:00Z"}) {
            long pressed = Instant.parse(at).toEpochMilli();
            w.presses.put("door", pressed);
            w.now = pressed + 59 * Engine.MIN; // 03:29 in spring, second 01:29 in fall
            assertEquals(pressed + 60 * Engine.MIN, Engine.nextDue(r, w));
        }
    }

    @Test public void newDailyWindowRestartsGraceEvenWithoutAnIdleTick() {
        Cfg c = new Cfg();
        Cfg.Place p = new Cfg.Place();
        p.id = "site";
        c.places.add(p);
        Cfg.Rule r = new Cfg.Rule();
        r.id = "daily";
        r.place = p.id;
        r.start = r.end = 0;
        c.rules.add(r);
        Engine engine = new Engine();
        Engine.World w = new Engine.World();
        w.zone = ZoneOffset.UTC;
        long midnight = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli();
        w.now = midnight - 11 * Engine.MIN;
        assertFalse(engine.evaluate(c, w).get(0).beeping());
        w.now = midnight - 1;
        assertTrue(engine.evaluate(c, w).get(0).beeping());
        w.now = midnight;
        assertEquals(midnight + 10 * Engine.MIN, engine.evaluate(c, w).get(0).beepsAt);
    }

    @Test public void accuracyCapAndFreshnessAtDateLine() {
        Cfg.Place p = new Cfg.Place();
        p.hasGps = true;
        p.radius = 100;
        p.lon = 179.9995;
        Engine.World w = new Engine.World();
        w.hasFix = true;
        w.fixTime = 1000000L;
        w.now = w.fixTime + 10 * Engine.MIN;
        w.lon = -179.9995; // About 111 m away, just across the date line.
        w.acc = 12;
        assertEquals(Boolean.TRUE, Engine.at(p, w));
        w.acc = 10;
        assertEquals(Boolean.FALSE, Engine.at(p, w));
        w.acc = 300;
        w.lon = -179.9985; // About 222 m. Only 100 m of uncertainty is credited.
        assertEquals(Boolean.FALSE, Engine.at(p, w));
        w.acc = 301;
        assertNull(Engine.at(p, w));
        w.acc = 10;
        w.now++;
        assertNull(Engine.at(p, w));
    }

    @Test public void expiredWifiStopsOverridingFreshGps() {
        Cfg.Place p = new Cfg.Place();
        p.hasGps = true;
        p.wifi.add("access-point");
        Engine.World w = new Engine.World();
        w.wifi.add("access-point");
        w.wifiTime = 1_000_000L;
        w.hasFix = true;
        w.lat = 1;
        w.now = w.fixTime = w.wifiTime + 5 * Engine.MIN;
        assertEquals(Boolean.TRUE, Engine.at(p, w));
        w.now++;
        assertEquals(Boolean.FALSE, Engine.at(p, w));
    }
}

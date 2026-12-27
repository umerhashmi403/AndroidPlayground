package app.pavlokguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

public class EngineTest {
    private static final ZoneId Z = ZoneId.of("Europe/Berlin");
    private final Cfg cfg = new Cfg();
    private final Engine engine = new Engine();
    private final Engine.World w = new Engine.World();
    private final Cfg.Rule rule = new Cfg.Rule();

    /** 2027-01-04 is a Monday. */
    private static long t(int day, int h, int m) {
        return LocalDateTime.of(2027, 1, day, h, m).atZone(Z).toInstant().toEpochMilli();
    }

    @Before public void setUp() {
        w.zone = Z;
        rule.id = "r";
        rule.name = "Gym";
        rule.start = 9 * 60;
        rule.end = 17 * 60;
        cfg.rules.add(rule);
        Cfg.Place p = new Cfg.Place();
        p.id = "gym";
        p.name = "the gym";
        p.hasGps = true;
        p.lat = 52.5200;
        p.lon = 13.4050;
        p.radius = 100;
        cfg.places.add(p);
        rule.place = "gym";
        for (String id : new String[] {"a", "b"}) {
            Cfg.Tag tag = new Cfg.Tag();
            tag.id = id;
            tag.name = id.toUpperCase();
            cfg.tags.add(tag);
        }
    }

    private List<Engine.Broken> eval(long now) {
        w.now = now;
        return engine.evaluate(cfg, w);
    }

    private void fix(long time, double lat) {
        w.hasFix = true;
        w.fixTime = time;
        w.lat = lat;
        w.lon = 13.4050;
        w.acc = 10;
    }

    @Test public void windowEdges() {
        assertEquals(-1, Engine.windowStart(rule, t(4, 8, 59), Z));
        assertEquals(t(4, 9, 0), Engine.windowStart(rule, t(4, 9, 0), Z));
        assertEquals(-1, Engine.windowStart(rule, t(4, 17, 0), Z));
    }

    @Test public void overnightWindowBelongsToItsStartingDay() {
        rule.start = 22 * 60;
        rule.end = 6 * 60;
        rule.days = 1; // Monday
        assertEquals(t(4, 22, 0), Engine.windowStart(rule, t(5, 5, 59), Z));
        assertEquals(-1, Engine.windowStart(rule, t(5, 6, 0), Z));
        assertEquals(-1, Engine.windowStart(rule, t(4, 5, 0), Z));
        assertEquals(-1, Engine.windowStart(rule, t(5, 23, 0), Z));
    }

    @Test public void sameStartAndEndMeansAllDay() {
        rule.start = rule.end = 7 * 60;
        assertEquals(t(4, 7, 0), Engine.windowStart(rule, t(5, 6, 59), Z));
        assertEquals(t(5, 7, 0), Engine.windowStart(rule, t(5, 7, 0), Z));
    }

    @Test public void atThePlaceIsFine() {
        fix(t(4, 10, 0), 52.5201);
        assertTrue(eval(t(4, 10, 0)).isEmpty());
    }

    @Test public void awayBeepsOnlyAfterTheGrace() {
        fix(t(4, 10, 0), 52.5300);
        assertFalse(eval(t(4, 10, 0)).get(0).beeping());
        fix(t(4, 10, 4), 52.5300);
        assertFalse(eval(t(4, 10, 4)).get(0).beeping());
        fix(t(4, 10, 5), 52.5300);
        assertTrue(eval(t(4, 10, 5)).get(0).beeping());
    }

    @Test public void comingBackResetsTheGrace() {
        fix(t(4, 10, 0), 52.5300);
        eval(t(4, 10, 0));
        fix(t(4, 10, 3), 52.5200);
        assertTrue(eval(t(4, 10, 3)).isEmpty());
        fix(t(4, 10, 6), 52.5300);
        assertFalse(eval(t(4, 10, 6)).get(0).beeping());
    }

    @Test public void noLocationGetsLongerThenBeeps() {
        assertFalse(eval(t(4, 10, 0)).get(0).beeping());
        assertFalse(eval(t(4, 10, 9)).get(0).beeping());
        assertTrue(eval(t(4, 10, 10)).get(0).beeping());
    }

    @Test public void oldFixDoesNotCount() {
        fix(t(4, 9, 30), 52.5200);
        assertEquals("can't tell where you are", eval(t(4, 10, 0)).get(0).why);
    }

    @Test public void fakedLocationDoesNotCount() {
        fix(t(4, 10, 0), 52.5200);
        w.mock = true;
        assertEquals("the location is faked", eval(t(4, 10, 0)).get(0).why);
        assertTrue(eval(t(4, 10, 5)).get(0).beeping());
    }

    @Test public void wifiRecognisesThePlaceWithoutGps() {
        cfg.places.get(0).wifi.add("aa");
        cfg.places.get(0).wifi.add("bb");
        cfg.places.get(0).wifi.add("cc");
        w.wifi.add("bb");
        w.wifiTime = t(4, 10, 0);
        w.now = t(4, 10, 0);
        assertNull(Engine.at(cfg.places.get(0), w));
        w.wifi.add("cc");
        assertEquals(Boolean.TRUE, Engine.at(cfg.places.get(0), w));
        w.now = t(4, 10, 6);
        assertNull(Engine.at(cfg.places.get(0), w));
    }

    @Test public void stayAway() {
        rule.type = Cfg.Rule.STAY_AWAY;
        rule.graceMin = 0;
        fix(t(4, 10, 0), 52.5200);
        assertTrue(eval(t(4, 10, 0)).get(0).beeping());
        fix(t(4, 10, 1), 52.5300);
        assertTrue(eval(t(4, 10, 1)).isEmpty());
    }

    @Test public void checkInCountsFromTheWindowStartThenFromEachPress() {
        rule.type = Cfg.Rule.CHECK_IN;
        rule.tags.add("a");
        rule.everyMin = 60;
        w.presses.put("a", t(4, 8, 59));
        assertTrue(eval(t(4, 9, 59)).isEmpty());
        assertTrue(eval(t(4, 10, 0)).get(0).beeping());
        w.presses.put("a", t(4, 10, 2));
        assertTrue(eval(t(4, 10, 2)).isEmpty());
        assertEquals(t(4, 11, 2), Engine.nextDue(rule, w));
        assertTrue(eval(t(4, 11, 2)).get(0).beeping());
    }

    @Test public void everyTickedButtonHasToBePressed() {
        rule.type = Cfg.Rule.CHECK_IN;
        rule.tags.add("a");
        rule.tags.add("b");
        w.presses.put("a", t(4, 9, 50));
        assertEquals("press B", eval(t(4, 10, 5)).get(0).why);
    }

    @Test public void offRulesAreIgnored() {
        rule.type = Cfg.Rule.ALWAYS;
        assertTrue(eval(t(4, 10, 0)).get(0).beeping());
        rule.on = false;
        assertTrue(eval(t(4, 10, 0)).isEmpty());
    }

    @Test public void sensorsWakeUpAheadOfTheWindow() {
        assertTrue(Engine.needs(cfg, t(4, 8, 51), Z, 10, Cfg.Rule.BE_AT));
        assertFalse(Engine.needs(cfg, t(4, 8, 40), Z, 10, Cfg.Rule.BE_AT));
        assertFalse(Engine.needs(cfg, t(4, 10, 0), Z, 10, Cfg.Rule.CHECK_IN));
    }

    @Test public void settingsSurviveSaving() throws Exception {
        cfg.watch = "C0:11:22:33:44:55";
        cfg.lockStart = 5;
        cfg.lockEnd = 10;
        cfg.passwordEndsLock = false;
        cfg.places.get(0).wifi.add("aa");
        rule.tags.add("b");
        Cfg back = Cfg.fromJson(cfg.toJson());
        assertEquals(cfg.toJson(), back.toJson());
        assertTrue(back.lockActive(5));
        assertFalse(back.lockActive(10));
        assertTrue(back.lockPending(4));
    }
}

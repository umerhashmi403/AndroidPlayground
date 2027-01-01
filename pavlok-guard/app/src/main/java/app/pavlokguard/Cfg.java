package app.pavlokguard;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Everything the user configures. Plain data with a JSON form; no Android classes, so it's unit-tested. */
final class Cfg {
    static final class Place {
        String id, name = "";
        double lat, lon;
        boolean hasGps;
        int radius = 100;
        /** Wi-Fi access points (BSSIDs) in range when the place was saved; this is what works indoors. */
        final List<String> wifi = new ArrayList<>();
    }

    /** A Bluetooth check-in button. */
    static final class Tag {
        String id, name = "", mac = "", key = "";
        /** Presses heard more weakly than this don't count: the phone has to be near the button. */
        int minRssi = -85;
    }

    static final class Rule {
        static final int BE_AT = 0, STAY_AWAY = 1, CHECK_IN = 2, ALWAYS = 3;
        String id, name = "";
        int type = BE_AT;
        /** Bit 0 is Monday. */
        int days = 0x7f;
        /** Minutes after midnight. An end at or before the start runs into the next day. */
        int start = 9 * 60, end = 17 * 60;
        String place = "";
        final List<String> tags = new ArrayList<>();
        int everyMin = 60;
        int graceMin = 5;
        boolean on = true;
    }

    String watch = "", watchName = "";
    boolean enforcing;
    int beeps = 10, everySec = 60, level = 100, onMs = 200, offMs = 200;
    /** Sound the phone's own alarm speaker for a beep the watch didn't take. */
    boolean phoneBackup = true;
    /** While the timed lock runs, the watch being unreachable this long counts as breaking a rule. */
    int missingMin = 5;
    /** How long the emergency exit counts down before it lets go. */
    int exitMin = 15;
    long lockStart, lockEnd;
    /** Whether the Pavlok password can end a timed lock early. */
    boolean passwordEndsLock = true;
    /** Block every app but the essential ones, and all installing, at all times. */
    boolean blockApps = true;
    /** The user's changes to the standard list of essential apps. */
    final List<String> appsAllowed = new CopyOnWriteArrayList<>(), appsRemoved = new CopyOnWriteArrayList<>();
    /** Apps without an icon that the user blocks as well. */
    final List<String> appsBlocked = new CopyOnWriteArrayList<>();
    final List<Place> places = new ArrayList<>();
    final List<Tag> tags = new ArrayList<>();
    final List<Rule> rules = new ArrayList<>();

    boolean lockActive(long now) { return lockStart <= now && now < lockEnd; }
    boolean lockPending(long now) { return now < lockStart && lockStart < lockEnd; }

    Place place(String id) { for (Place p : places) if (p.id.equals(id)) return p; return null; }
    Tag tag(String id) { for (Tag t : tags) if (t.id.equals(id)) return t; return null; }
    Tag tagByMac(String mac) { for (Tag t : tags) if (t.mac.equalsIgnoreCase(mac)) return t; return null; }

    String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1).put("watch", watch).put("watchName", watchName).put("enforcing", enforcing)
                    .put("beeps", beeps).put("everySec", everySec).put("level", level)
                    .put("onMs", onMs).put("offMs", offMs).put("phoneBackup", phoneBackup)
                    .put("missingMin", missingMin).put("exitMin", exitMin)
                    .put("lockStart", lockStart).put("lockEnd", lockEnd).put("passwordEndsLock", passwordEndsLock)
                    .put("blockApps", blockApps).put("appsAllowed", new JSONArray(appsAllowed))
                    .put("appsRemoved", new JSONArray(appsRemoved))
                    .put("appsBlocked", new JSONArray(appsBlocked));
            JSONArray a = new JSONArray();
            for (Place p : places) {
                a.put(new JSONObject().put("id", p.id).put("name", p.name).put("lat", p.lat).put("lon", p.lon)
                        .put("hasGps", p.hasGps).put("radius", p.radius).put("wifi", new JSONArray(p.wifi)));
            }
            o.put("places", a);
            a = new JSONArray();
            for (Tag t : tags) {
                a.put(new JSONObject().put("id", t.id).put("name", t.name).put("mac", t.mac).put("key", t.key)
                        .put("minRssi", t.minRssi));
            }
            o.put("tags", a);
            a = new JSONArray();
            for (Rule r : rules) {
                a.put(new JSONObject().put("id", r.id).put("name", r.name).put("type", r.type).put("days", r.days)
                        .put("start", r.start).put("end", r.end).put("place", r.place)
                        .put("tags", new JSONArray(r.tags)).put("everyMin", r.everyMin)
                        .put("graceMin", r.graceMin).put("on", r.on));
            }
            o.put("rules", a);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static Cfg fromJson(String s) throws JSONException {
        Cfg c = new Cfg();
        JSONObject o = new JSONObject(s);
        c.watch = o.optString("watch", "");
        c.watchName = o.optString("watchName", "");
        c.enforcing = o.optBoolean("enforcing");
        c.beeps = clamp(o.optInt("beeps", 10), 1, 30);
        c.everySec = clamp(o.optInt("everySec", 60), 15, 3600);
        c.level = clamp(o.optInt("level", 100), 10, 100);
        c.onMs = clamp(o.optInt("onMs", 200), 50, 2000);
        c.offMs = clamp(o.optInt("offMs", 200), 50, 2000);
        c.phoneBackup = o.optBoolean("phoneBackup", true);
        c.missingMin = clamp(o.optInt("missingMin", 5), 1, 120);
        c.exitMin = clamp(o.optInt("exitMin", 15), 1, 240);
        c.lockStart = o.optLong("lockStart");
        c.lockEnd = o.optLong("lockEnd");
        c.passwordEndsLock = o.optBoolean("passwordEndsLock", true);
        c.blockApps = o.optBoolean("blockApps", true);
        strings(o.optJSONArray("appsAllowed"), c.appsAllowed);
        strings(o.optJSONArray("appsRemoved"), c.appsRemoved);
        strings(o.optJSONArray("appsBlocked"), c.appsBlocked);
        JSONArray a = o.optJSONArray("places");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Place p = new Place();
            p.id = x.getString("id");
            p.name = x.optString("name");
            p.lat = x.optDouble("lat", 0);
            p.lon = x.optDouble("lon", 0);
            p.hasGps = x.optBoolean("hasGps");
            p.radius = x.optInt("radius", 100);
            strings(x.optJSONArray("wifi"), p.wifi);
            c.places.add(p);
        }
        a = o.optJSONArray("tags");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Tag t = new Tag();
            t.id = x.getString("id");
            t.name = x.optString("name");
            t.mac = x.optString("mac");
            t.key = x.optString("key");
            t.minRssi = x.optInt("minRssi", -85);
            c.tags.add(t);
        }
        a = o.optJSONArray("rules");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Rule r = new Rule();
            r.id = x.getString("id");
            r.name = x.optString("name");
            r.type = x.optInt("type");
            r.days = x.optInt("days", 0x7f);
            r.start = x.optInt("start");
            r.end = x.optInt("end");
            r.place = x.optString("place", "");
            strings(x.optJSONArray("tags"), r.tags);
            r.everyMin = Math.max(1, x.optInt("everyMin", 60));
            r.graceMin = Math.max(0, x.optInt("graceMin", 5));
            r.on = x.optBoolean("on", true);
            c.rules.add(r);
        }
        return c;
    }

    private static void strings(JSONArray a, List<String> out) {
        for (int i = 0; a != null && i < a.length(); i++) out.add(a.optString(i));
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}

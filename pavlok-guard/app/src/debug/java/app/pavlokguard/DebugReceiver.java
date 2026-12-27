package app.pavlokguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** Lets the emulator tests set things up without tapping through every screen. Not in the release APK. */
public class DebugReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Store s = Store.get(c);
        if (i.hasExtra("keepAdb")) s.num(Guard.KEEP_ADB, i.getIntExtra("keepAdb", 0));
        String b64 = i.getStringExtra("cfg");
        if (b64 != null) {
            try {
                JSONObject now = new JSONObject(s.cfg().toJson());
                JSONObject add = new JSONObject(new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8));
                for (Iterator<String> k = add.keys(); k.hasNext(); ) { String n = k.next(); now.put(n, add.get(n)); }
                Cfg from = Cfg.fromJson(now.toString()), to = s.cfg();
                to.watch = from.watch; to.watchName = from.watchName; to.enforcing = from.enforcing;
                to.exitMin = from.exitMin; to.missingMin = from.missingMin;
                to.rules.clear(); to.rules.addAll(from.rules);
                to.tags.clear(); to.tags.addAll(from.tags);
                to.places.clear(); to.places.addAll(from.places);
                s.save();
                s.log("Test settings loaded");
            } catch (JSONException e) {
                s.log("Test settings unreadable: " + e);
            }
        }
        if (EnforcerService.running != null) EnforcerService.running.poke();
    }
}

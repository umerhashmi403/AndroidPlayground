package app.pavlokguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the service after a restart or an update, and from the watchdog alarm in case it was killed. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { EnforcerService.start(c); }
}

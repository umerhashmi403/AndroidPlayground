package app.pavlokguard;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;

/** Beeps on the phone's own speaker, as loud as it goes, for when the watch can't. */
final class Siren {
    private final Context ctx;
    private final Handler h;
    private ToneGenerator tone;

    Siren(Context c, Handler h) { ctx = c; this.h = h; }

    void beep(int count, int onMs, int offMs) {
        stop();
        try {
            AudioManager am = ctx.getSystemService(AudioManager.class);
            if (am.getMode() == AudioManager.MODE_IN_CALL) return; // Never over a call; it may be an emergency.
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            tone = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
        } catch (RuntimeException e) {
            Store.get(ctx).log("The phone speaker isn't available: " + e.getMessage());
            return;
        }
        ToneGenerator mine = tone;
        for (int i = 0; i < count; i++) {
            h.postDelayed(() -> { if (tone == mine) mine.startTone(ToneGenerator.TONE_CDMA_HIGH_L, onMs); },
                    (long) i * (onMs + offMs));
        }
        h.postDelayed(() -> { if (tone == mine) stop(); }, (long) count * (onMs + offMs) + 300);
    }

    void stop() {
        if (tone != null) tone.release();
        tone = null;
    }
}

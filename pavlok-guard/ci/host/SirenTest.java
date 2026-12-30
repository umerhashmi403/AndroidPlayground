package app.pavlokguard;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;

public final class SirenTest {
    private static void test(String name, boolean inCall, boolean stop, boolean callAfterFirst, int expected) {
        Context context = new Context();
        Handler handler = new Handler();
        Siren siren = new Siren(context, handler);
        ToneGenerator.requests = 0;
        if (inCall) context.audio.mode = AudioManager.MODE_IN_CALL;
        siren.beep(10, 200, 200);
        handler.advanceTo(250); // After tone one and before tone two.
        if (ToneGenerator.requests != (inCall ? 0 : 1)) throw new AssertionError(name + ": first tone");
        if (inCall && context.audio.volumeChanges != 0) throw new AssertionError("volume changed during call");
        if (stop) siren.stop();
        if (callAfterFirst) context.audio.mode = AudioManager.MODE_IN_CALL;
        handler.advanceTo(5000);
        if (ToneGenerator.requests != expected) {
            throw new AssertionError(name + ": expected " + expected + " total tone requests, got "
                    + ToneGenerator.requests);
        }
        java.lang.System.out.println("PASS " + name);
    }

    public static void main(String[] args) {
        test("ordinary burst", false, false, false, 10);
        test("call already active", true, false, false, 0);
        test("explicit stop cancels queued tones", false, true, false, 1);
        test("call begins during burst", false, false, true, 1);
    }
}

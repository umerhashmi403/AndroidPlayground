package android.media;

/** Records API requests. It never produces any sound. */
public class ToneGenerator {
    public static final int MAX_VOLUME = 100, TONE_CDMA_HIGH_L = 1;
    public static int requests;
    private boolean released;
    public ToneGenerator(int stream, int volume) {}
    public boolean startTone(int tone, int duration) {
        if (released) throw new AssertionError("tone requested after release()");
        requests++;
        return true;
    }
    public void release() { released = true; }
}

package android.media;

public class AudioManager {
    public static final int STREAM_ALARM = 4, MODE_IN_CALL = 2;
    public int mode, volumeChanges;
    public int getMode() { return mode; }
    public int getStreamMaxVolume(int stream) { return 7; }
    public void setStreamVolume(int stream, int value, int flags) { volumeChanges++; }
}

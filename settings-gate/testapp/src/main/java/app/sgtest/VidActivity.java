package app.sgtest;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.DnsResolver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Rational;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * An app with its own video player, for the video-blocking tests. Extra "mode":
 * video (extras "view": surface or texture, "clip": sound or silent, "size": full or small,
 * "pip": float when left), still (a page of text), list (a long page to scroll), pages (a new page
 * every 5 seconds, all at once, like someone tapping through an app), music and stopmusic (a sound
 * playing in the background, like a music app), freeze (a page whose app stops answering 2 s later,
 * for 25 s), call (a call screen, with the phone's sound in call mode), hangup, and dns (looks up
 * a site's TXT records, too big an answer for one small packet, and logs how much came back).
 * Extra "popup" on a video adds a second small window of this app over it, as floating controls do.
 */
public class VidActivity extends Activity {
    private MediaPlayer player;
    private boolean pip;
    private PopupWindow popup;
    private final Handler turn = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        show(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        stop();
        show(i);
    }

    private void show(Intent i) {
        String mode = i.getStringExtra("mode");
        pip = i.getBooleanExtra("pip", false);
        turn.removeCallbacksAndMessages(null);
        if (popup != null) popup.dismiss();
        popup = null;
        AudioManager am = getSystemService(AudioManager.class);
        if ("call".equals(mode)) am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        if ("hangup".equals(mode)) am.setMode(AudioManager.MODE_NORMAL);
        if ("freeze".equals(mode)) turn.postDelayed(() -> {
            Log.i("SGTest", "frozen");
            SystemClock.sleep(25_000);
            Log.i("SGTest", "answering again");
        }, 2000);
        if ("dns".equals(mode)) lookUp("google.com");
        if ("pages".equals(mode)) {
            page(0);
            return;
        }
        if ("music".equals(mode) || "stopmusic".equals(mode)) {
            Intent tone = new Intent(this, ToneService.class);
            if ("music".equals(mode)) startForegroundService(tone);
            else stopService(tone);
        }
        if ("video".equals(mode)) {
            boolean small = "small".equals(i.getStringExtra("size"));
            FrameLayout page = new FrameLayout(this);
            page.setBackgroundColor(Color.WHITE);
            View v = "texture".equals(i.getStringExtra("view")) ? texture(i) : surface(i);
            page.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    small ? getResources().getDisplayMetrics().heightPixels / 5 : ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
            setContentView(page);
            if (i.getBooleanExtra("popup", false)) page.post(() -> {
                TextView t = new TextView(this);
                t.setText("controls");
                t.setBackgroundColor(Color.DKGRAY);
                t.setTextColor(Color.WHITE);
                popup = new PopupWindow(t, 400, 160);   // not focusable: the player stays usable
                popup.showAtLocation(page, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, 200);
            });
            return;
        }
        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        int n = "list".equals(mode) ? 600 : 12;
        for (int k = 0; k < n; k++) {
            TextView t = new TextView(this);
            t.setText("Line " + k + " of a page with nothing moving on it");
            t.setTextSize(20);
            t.setPadding(40, 30, 40, 30);
            t.setBackgroundColor(k % 3 == 0 ? Color.DKGRAY : Color.WHITE);
            t.setTextColor(k % 3 == 0 ? Color.WHITE : Color.BLACK);
            lines.addView(t);
        }
        ScrollView s = new ScrollView(this);
        s.addView(lines);
        setContentView(s);
    }

    private void lookUp(String name) {
        final long start = SystemClock.elapsedRealtime();
        DnsResolver.getInstance().rawQuery(null, name, DnsResolver.CLASS_IN, 16 /* TXT */, DnsResolver.FLAG_NO_CACHE_LOOKUP,
                getMainExecutor(), null, new DnsResolver.Callback<byte[]>() {
                    @Override
                    public void onAnswer(byte[] answer, int rcode) {
                        Log.i("SGTest", "dns answer: " + answer.length + " bytes, code " + rcode + ", after "
                                + (SystemClock.elapsedRealtime() - start) + " ms");
                    }

                    @Override
                    public void onError(DnsResolver.DnsException e) {
                        Log.i("SGTest", "dns failed: " + e + " after " + (SystemClock.elapsedRealtime() - start) + " ms");
                    }
                });
    }

    private void page(int n) {
        TextView t = new TextView(this);
        t.setText("Page " + n);
        t.setTextSize(40);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(n % 2 == 0 ? Color.LTGRAY : Color.rgb(20, 60, 90));
        t.setTextColor(n % 2 == 0 ? Color.BLACK : Color.WHITE);
        setContentView(t);
        turn.postDelayed(() -> page(n + 1), 5000);
    }

    private int clip(Intent i) {
        return "silent".equals(i.getStringExtra("clip")) ? R.raw.clip_silent : R.raw.clip_sound;
    }

    private View surface(Intent i) {
        SurfaceView v = new SurfaceView(this);
        v.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder h) {
                play(clip(i), h.getSurface());
            }

            @Override
            public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder h) {
                stop();
            }
        });
        return v;
    }

    private View texture(Intent i) {
        TextureView v = new TextureView(this);
        v.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                play(clip(i), new Surface(t));
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                stop();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture t) {
            }
        });
        return v;
    }

    private void play(int raw, Surface s) {
        stop();
        try {
            player = MediaPlayer.create(this, raw, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(), 0);
            player.setSurface(s);
            player.setLooping(true);
            player.start();
            Log.i("SGTest", "video playing");
        } catch (RuntimeException e) {
            Log.w("SGTest", "video failed", e);
        }
    }

    private void stop() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onUserLeaveHint() {
        if (pip) enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
    }

    @Override
    protected void onDestroy() {
        if (popup != null) popup.dismiss();
        turn.removeCallbacksAndMessages(null);
        stop();
        super.onDestroy();
    }
}

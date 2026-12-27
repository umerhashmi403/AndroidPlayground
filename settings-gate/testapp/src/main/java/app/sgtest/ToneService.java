package app.sgtest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** Plays sound in the background like a music app, for the video-blocking tests. */
public class ToneService extends Service {
    private MediaPlayer player;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("tone", "Music", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "tone")
                .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("SG test music").build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(2, n);
        if (player == null) {
            player = MediaPlayer.create(this, R.raw.clip_sound, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(), 0);
            player.setLooping(true);
            player.start();
            Log.i("SGTest", "music playing");
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (player != null) player.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

package app.settingsgate;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Notices a video playing in an app that video blocking covers (2.14; the rules are in
 * {@link VideoSense}). Runs only while video blocking is on, the screen is on and a covered app is
 * showing. Every second and a half it takes a screenshot, shrinks it to a grid of brightness values
 * and drops it: the picture is never written down or kept.
 */
final class VideoWatch {
    private static final long EVERY_MS = 1500, IDLE_EVERY_MS = 3000;
    /** Cells across the screen; about 30 pixels each on a phone. */
    private static final int COLUMNS = 36;
    private static final int LOG_MAX = 240;
    private static final ArrayDeque<String> readings = new ArrayDeque<>();

    /** One covered app's window at the time of a reading. */
    private static final class Win {
        final int id;
        final String pkg;
        final Rect bounds = new Rect();
        final List<Rect> above = new ArrayList<>();   // windows drawn over it

        Win(int id, String pkg) {
            this.id = id;
            this.pkg = pkg;
        }
    }

    private final AccessibilityService service;
    private final Handler handler;
    private final Runnable onClose;
    private final WindowOwners owners;
    private final Supplier<List<AccessibilityWindowInfo>> onScreen;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, VideoSense> senses = new HashMap<>();
    /** By window: an app can have several up, each in its own place. */
    private final Map<Integer, Rect> lastBounds = new HashMap<>();
    private final Map<String, Long> lastScroll = new HashMap<>();
    private final Set<String> camerasInUse = new HashSet<>();
    private boolean active, waiting, scrollEvents;
    private long askedAt;
    private int still;
    // Worker thread only.
    private int[] lastGrid;
    private long lastGridAt;

    private final CameraManager.AvailabilityCallback cameras = new CameraManager.AvailabilityCallback() {
        @Override
        public void onCameraUnavailable(String id) {
            camerasInUse.add(id);
        }

        @Override
        public void onCameraAvailable(String id) {
            camerasInUse.remove(id);
        }
    };

    VideoWatch(AccessibilityService service, Handler handler, WindowOwners owners,
            Supplier<List<AccessibilityWindowInfo>> onScreen, Runnable onClose) {
        this.service = service;
        this.handler = handler;
        this.owners = owners;
        this.onScreen = onScreen;
        this.onClose = onClose;
    }

    private final Runnable tick = this::look;

    /** From the watchdog on window changes and every few seconds (main thread). */
    void poke() {
        if (active || !VideoRule.running() || Build.VERSION.SDK_INT < 30) return;
        if (coveredWindows().isEmpty()) return;
        active = true;
        still = 0;
        lastBounds.clear();
        worker.execute(() -> lastGrid = null);
        listen(true);
        look();
    }

    void scrolled(String pkg) {
        lastScroll.put(pkg, SystemClock.elapsedRealtime());
    }

    void stop() {
        handler.removeCallbacks(tick);
        if (active) listen(false);
        active = false;
        worker.shutdown();
    }

    /** Scrolling events and the camera's state matter only while looking. */
    private void listen(boolean on) {
        try {
            AccessibilityServiceInfo info = service.getServiceInfo();
            if (info != null && scrollEvents != on) {
                if (on) info.eventTypes |= AccessibilityEvent.TYPE_VIEW_SCROLLED;
                else info.eventTypes &= ~AccessibilityEvent.TYPE_VIEW_SCROLLED;
                service.setServiceInfo(info);
                scrollEvents = on;
            }
        } catch (RuntimeException e) {
            Log.w(Gate.TAG, "video blocking: scroll events", e);
        }
        try {
            CameraManager cm = service.getSystemService(CameraManager.class);
            if (cm == null) return;
            cm.unregisterAvailabilityCallback(cameras);
            camerasInUse.clear();
            if (on) cm.registerAvailabilityCallback(cameras, handler);
        } catch (RuntimeException e) {
            Log.w(Gate.TAG, "video blocking: camera state", e);
        }
    }

    private List<Win> coveredWindows() {
        List<Win> out = new ArrayList<>();
        try {
            List<Rect> above = new ArrayList<>();
            for (AccessibilityWindowInfo w : onScreen.get()) { // topmost first
                int type = w.getType();
                boolean app = type == AccessibilityWindowInfo.TYPE_APPLICATION;
                if (!app && type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                Rect b = new Rect();
                w.getBoundsInScreen(b);
                if (app) {
                    String p = owners.of(w);
                    if (p != null && VideoRule.covers(service, p) && !VideoRule.isClosed(p) && !b.isEmpty()) {
                        Win win = new Win(w.getId(), p);
                        win.bounds.set(b);
                        win.above.addAll(above);
                        out.add(win);
                    }
                }
                above.add(b);
            }
        } catch (RuntimeException e) {
            Log.w(Gate.TAG, "video blocking: windows", e);
        }
        return out;
    }

    private void look() {
        handler.removeCallbacks(tick);
        if (!active) return;
        List<Win> windows = VideoRule.running() && screenOn() ? coveredWindows() : new ArrayList<>();
        if (windows.isEmpty()) {
            active = false;
            listen(false);
            // Leaving the app for a moment doesn't restart its count; VideoSense runs it down.
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (!waiting || now - askedAt > 10_000) {
            waiting = true;
            askedAt = now;
            final boolean sound = mediaSound();
            final boolean call = inCall();
            final boolean camera = !camerasInUse.isEmpty();
            final Set<Integer> unclear = new HashSet<>(); // windows that say nothing this time
            final Set<Integer> ids = new HashSet<>();
            for (Win w : windows) {
                Rect before = lastBounds.put(w.id, new Rect(w.bounds));
                Long scroll = lastScroll.get(w.pkg);
                if (before == null || !before.equals(w.bounds)
                        || scroll != null && now - scroll < EVERY_MS + 700) unclear.add(w.id);
                ids.add(w.id);
            }
            lastBounds.keySet().retainAll(ids);
            try {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, new AccessibilityService.TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(AccessibilityService.ScreenshotResult shot) {
                        try {
                            read(shot, windows, sound, call, camera, unclear);
                        } catch (RuntimeException | OutOfMemoryError e) {
                            Log.w(Gate.TAG, "video blocking: reading the screen failed", e);
                        } finally {
                            handler.post(() -> waiting = false);
                        }
                    }

                    @Override
                    public void onFailure(int code) {
                        note("no picture (error " + code + ")");
                        handler.post(() -> waiting = false);
                    }
                });
            } catch (RuntimeException e) {
                waiting = false;
                Log.w(Gate.TAG, "video blocking: screenshot refused", e);
            }
        }
        handler.postDelayed(tick, still >= 4 ? IDLE_EVERY_MS : EVERY_MS);
    }

    /** On the worker: compares this picture with the last one, app by app. */
    private void read(AccessibilityService.ScreenshotResult shot, List<Win> windows, boolean sound,
            boolean call, boolean camera, Set<Integer> unclear) {
        long at = SystemClock.elapsedRealtime();
        final int[] grid;
        int width, height;
        HardwareBuffer buffer = shot.getHardwareBuffer();
        try {
            Bitmap hard = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (hard == null) return;
            Bitmap soft = hard.copy(Bitmap.Config.ARGB_8888, false);
            hard.recycle();
            if (soft == null) return;
            width = soft.getWidth();
            height = soft.getHeight();
            grid = grid(soft);
            soft.recycle();
        } finally {
            buffer.close();
        }
        int[] before = at - lastGridAt <= IDLE_EVERY_MS + 2500 ? lastGrid : null;
        lastGrid = grid;
        lastGridAt = at;
        boolean anyMoving = false;
        // One reading per app, over all of its windows that say something: a second window (small
        // controls, a floating video over the app's own screen) used to spoil every reading (2.14.1).
        Map<String, boolean[]> masks = new java.util.LinkedHashMap<>();
        Set<String> clear = new HashSet<>();
        for (Win w : windows) {
            boolean[] all = masks.computeIfAbsent(w.pkg, k -> new boolean[grid.length]);
            if (before == null || unclear.contains(w.id)) continue;
            clear.add(w.pkg);
            boolean[] one = mask(w, width, height, grid.length);
            for (int i = 0; i < one.length; i++) all[i] |= one[i];
        }
        for (Map.Entry<String, boolean[]> e : masks.entrySet()) {
            final String pkg = e.getKey();
            boolean[] mask = e.getValue();
            VideoSense sense = senses.get(pkg);
            if (sense == null) senses.put(pkg, sense = new VideoSense());
            boolean u = !clear.contains(pkg);
            double moving = u ? 0 : VideoSense.changed(before, grid, mask);
            double again = u ? 0 : sense.again(at, before, grid, mask);
            // A call, or the camera's own picture, isn't a video being watched.
            if (call || camera && !sound) moving = 0;
            sense.reading(at, moving, again, sound && !call, u);
            if (u || moving >= 0.01) anyMoving = true;
            note(pkg + "  moving " + Math.round(moving * 100) + "%, again " + Math.round(again * 100) + "%" + (sound ? "  media sound" : "  no sound")
                    + (call ? "  call" : "") + (camera ? "  camera" : "") + (u ? "  (unclear: scrolling or just opened)" : "")
                    + "  counted " + sense.watchedMs() / 1000 + " s");
            if (sense.watchedMs() >= VideoRule.plan(service).allowedS * 1000L) {
                VideoRule.close(service, pkg, sense.watchedMs());
                sense.reset();
                handler.post(onClose);
            }
        }
        final boolean quiet = !anyMoving && !sound;
        handler.post(() -> still = quiet ? still + 1 : 0);
    }

    private static int cell(int width) {
        return Math.max(1, width / COLUMNS);
    }

    /** Average brightness of nine points in each cell. */
    private static int[] grid(Bitmap b) {
        int cell = cell(Math.min(b.getWidth(), b.getHeight()));
        int cols = b.getWidth() / cell, rows = b.getHeight() / cell;
        int[] out = new int[cols * rows];
        int[] line = new int[b.getWidth()];
        for (int r = 0; r < rows; r++) {
            for (int k = 0; k < 3; k++) {
                b.getPixels(line, 0, b.getWidth(), 0, r * cell + cell * (2 * k + 1) / 6, b.getWidth(), 1);
                for (int c = 0; c < cols; c++) {
                    for (int j = 0; j < 3; j++) {
                        int px = line[c * cell + cell * (2 * j + 1) / 6];
                        out[r * cols + c] += (299 * (px >> 16 & 255) + 587 * (px >> 8 & 255) + 114 * (px & 255)) / 1000;
                    }
                }
            }
        }
        for (int i = 0; i < out.length; i++) out[i] /= 9;
        return out;
    }

    /** The cells that show this window: inside it and under no other window. */
    private static boolean[] mask(Win w, int width, int height, int length) {
        int cell = cell(Math.min(width, height));
        int cols = width / cell;
        boolean[] out = new boolean[length];
        for (int i = 0; i < length; i++) {
            int x = i % cols * cell + cell / 2, y = i / cols * cell + cell / 2;
            if (!w.bounds.contains(x, y)) continue;
            boolean covered = false;
            for (Rect a : w.above) if (a.contains(x, y)) covered = true;
            out[i] = !covered;
        }
        return out;
    }

    // ---- sound, calls, screen --------------------------------------------------------------------

    /** Is any app playing media sound? Android doesn't say which. */
    private boolean mediaSound() {
        try {
            AudioManager am = service.getSystemService(AudioManager.class);
            for (AudioPlaybackConfiguration a : am.getActivePlaybackConfigurations()) {
                AudioAttributes at = a.getAudioAttributes();
                int usage = at.getUsage();
                if ((usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_UNKNOWN)
                        && at.getContentType() != AudioAttributes.CONTENT_TYPE_SONIFICATION) return true;
            }
        } catch (RuntimeException e) {
            Log.w(Gate.TAG, "video blocking: sound", e);
        }
        return false;
    }

    private boolean inCall() {
        AudioManager am = service.getSystemService(AudioManager.class);
        int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
    }

    private boolean screenOn() {
        android.os.PowerManager pm = service.getSystemService(android.os.PowerManager.class);
        android.app.KeyguardManager km = service.getSystemService(android.app.KeyguardManager.class);
        return pm != null && pm.isInteractive() && (km == null || !km.isKeyguardLocked());
    }

    // ---- for the report --------------------------------------------------------------------------

    private void note(String text) {
        synchronized (readings) {
            readings.addLast(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + "  " + text);
            while (readings.size() > LOG_MAX) readings.removeFirst();
        }
        // To the log only in Diagnostics mode: a line every second and a half would crowd out the rest.
        if (Diagnostics.modeOn(service)) Log.i(Gate.TAG, "video: " + text);
    }

    static List<String> readings() {
        synchronized (readings) {
            return new ArrayList<>(readings);
        }
    }
}

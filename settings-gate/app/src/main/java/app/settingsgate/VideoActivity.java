package app.settingsgate;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Video blocking (2.14). Opened from the main screen, anyone can plan it (starts in, lasts) and,
 * once it's planned, only make it stricter; opened from Admin options (right after the password),
 * anything can be changed and it can be cancelled.
 */
public class VideoActivity extends Activity {
    static final String EXTRA_ADMIN = "admin";

    private boolean admin;
    private TextView status;
    private EditText startIn, lasts, allowed, closedFor;
    private TextView startLabel, lastsLabel;
    private CheckBox every;
    private Button cancel;
    private LinearLayout list;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    /** What the time fields said when filled in: an untouched field changes nothing. */
    private String shownStart = "", shownLasts = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        admin = getIntent().getBooleanExtra(EXTRA_ADMIN, false)
                && Gate.consumeAdminAuthorization();
        if (admin) {
            getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE);
        }
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(this);
        Ui.fit(scroll);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setFocusableInTouchMode(true); // or the first field takes the focus and hides the top
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(admin ? "Video blocking (password)" : "Video blocking");
        title.setTextAppearance(android.R.style.TextAppearance_Large);
        root.addView(title);

        status = new TextView(this);
        status.setId(R.id.videoStatus);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        startLabel = label(root, "");
        startIn = field(root, R.id.videoStartIn, "minutes, or 2h, 1d 6h", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        lastsLabel = label(root, "");
        lasts = field(root, R.id.videoLasts, "minutes, or 2h, 1d 6h", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        label(root, "Video allowed before an app is closed (seconds, 5 or more)");
        allowed = field(root, R.id.videoAllowed, "10", InputType.TYPE_CLASS_NUMBER);
        label(root, "Then keep that app closed for (minutes, 0 = just close it)");
        closedFor = field(root, R.id.videoClosedFor, "5", InputType.TYPE_CLASS_NUMBER);

        Button save = new Button(this);
        save.setId(R.id.videoSave);
        save.setText("Save");
        save.setOnClickListener(v -> save());
        root.addView(save);

        cancel = new Button(this);
        cancel.setId(R.id.videoCancel);
        cancel.setText("Cancel video blocking");
        cancel.setOnClickListener(v -> {
            VideoRule.cancel(this);
            toast("Video blocking cancelled.");
            fill();
        });
        root.addView(cancel);

        every = new CheckBox(this);
        every.setId(R.id.videoEvery);
        every.setText("Every app, including ones installed later (not games, unless ticked)");
        every.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(every);
        label(root, "Or tick the apps to cover. Map apps aren't offered (a moving map with music playing "
                + "looks like a video), nor are protected apps, the phone and the home screen.");
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        Button saveBelow = new Button(this);
        saveBelow.setText("Save");
        saveBelow.setOnClickListener(v -> save());
        root.addView(saveBelow);
        setContentView(scroll);
        fill();
    }

    private TextView label(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setPadding(0, (int) (6 * getResources().getDisplayMetrics().density), 0, 0);
        root.addView(t);
        return t;
    }

    private EditText field(LinearLayout root, int id, String hint, int type) {
        EditText e = new EditText(this);
        e.setId(id);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        root.addView(e);
        return e;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (admin) finish();
    }

    private static long minutesUp(long ms) {
        return Math.max(0, (ms + VideoPlan.MINUTE - 1) / VideoPlan.MINUTE);
    }

    private void fill() {
        boolean ready = Gate.isDeviceOwner(this) && Gate.hasPassword(this);
        VideoPlan p = VideoRule.plan(this);
        long now = VideoRule.now(this);
        VideoPlan.State s = p.state(now);
        boolean planned = s != VideoPlan.State.NONE;
        String rules = "While it runs, a covered app that plays video for the allowed time is closed, "
                + "and closed again each time it's opened until its time is up. Settings Gate notices a "
                + "video by comparing small pictures of the screen, which it never saves, so small, still "
                + "or protected videos can slip through.";
        String who = admin ? "Any change is allowed here."
                : planned ? "Without the password it can only get stricter: start sooner, end later, cover "
                        + "more apps, allow less video, keep apps closed for longer."
                : "Anyone can start it. Once saved, only the password holder can loosen or cancel it.";
        status.setText((!ready ? "This works once Settings Gate is set up and has a password.\n\n"
                : s == VideoPlan.State.RUNNING ? "On now, until " + VideoRule.when(this, p.end) + ".\n\n"
                : s == VideoPlan.State.WAITING ? "Starts " + VideoRule.when(this, p.start) + ", ends "
                        + VideoRule.when(this, p.end) + ".\n\n"
                : "Off.\n\n") + who + "\n\n" + rules);

        boolean running = s == VideoPlan.State.RUNNING;
        startLabel.setText(running ? "Starts in: already on" : "Starts in (0 = now)");
        startIn.setEnabled(!running);
        lastsLabel.setText(running ? "Time left" : "Lasts");
        shownStart = running ? "" : VideoPlan.formatMinutes(planned ? minutesUp(p.start - now) : 0);
        shownLasts = VideoPlan.formatMinutes(running ? minutesUp(p.end - now)
                : planned ? minutesUp(p.end - p.start) : 60);
        startIn.setText(shownStart);
        lasts.setText(shownLasts);
        allowed.setText(String.valueOf(p.allowedS));
        closedFor.setText(String.valueOf(p.closedMin));
        cancel.setVisibility(admin && planned ? android.view.View.VISIBLE : android.view.View.GONE);

        boolean lockTicks = planned && !admin;
        every.setChecked(p.every);
        every.setEnabled(!(lockTicks && p.every));
        list.removeAllViews();
        boxes.clear();
        List<String> apps = new ArrayList<>(VideoRule.candidates(this));
        for (String a : p.apps) if (!apps.contains(a)) apps.add(a);
        Collections.sort(apps, (a, b) -> {
            boolean ta = p.apps.contains(a), tb = p.apps.contains(b);
            if (ta != tb) return ta ? -1 : 1;
            return Limits.label(this, a).compareToIgnoreCase(Limits.label(this, b));
        });
        for (String a : apps) {
            CheckBox b = new CheckBox(this);
            boolean on = p.apps.contains(a);
            b.setText(Limits.label(this, a) + "\n" + a);
            b.setChecked(on);
            b.setContentDescription("block video " + a);
            if (on && lockTicks) b.setEnabled(false); // a ticked box stays ticked
            list.addView(b);
            boxes.put(a, b);
        }
    }

    private void save() {
        if (!Gate.isDeviceOwner(this) || !Gate.hasPassword(this)) return;
        VideoPlan old = VideoRule.plan(this);
        long now = VideoRule.now(this);
        VideoPlan.State s = old.state(now);
        String typedStart = startIn.getText().toString().trim(), typedLasts = lasts.getText().toString().trim();
        long x = s == VideoPlan.State.RUNNING ? 0 : VideoPlan.parseMinutes(typedStart);
        long y = VideoPlan.parseMinutes(typedLasts);
        if (x < 0 || y < 0) {
            toast("Type a time like 90 (minutes), 2h or 1d 6h, 30 days at most.");
            return;
        }
        int seconds, minutes;
        try {
            seconds = Integer.parseInt(allowed.getText().toString().trim());
            minutes = Integer.parseInt(closedFor.getText().toString().trim());
        } catch (NumberFormatException e) {
            toast("Type the seconds and minutes as whole numbers.");
            return;
        }
        if (seconds < VideoPlan.MIN_ALLOWED_S || seconds > VideoPlan.MAX_ALLOWED_S || minutes > VideoPlan.MAX_CLOSED_MIN) {
            toast("Seconds: 5 to 3600. Minutes closed: 0 to 1440.");
            return;
        }
        // An untouched field keeps the exact time; a typed one counts from now.
        boolean sameStart = s != VideoPlan.State.NONE && (s == VideoPlan.State.RUNNING || typedStart.equals(shownStart));
        boolean sameLasts = s != VideoPlan.State.NONE && typedLasts.equals(shownLasts);
        long start = sameStart ? old.start : now + x * VideoPlan.MINUTE;
        long end = s == VideoPlan.State.RUNNING ? (sameLasts ? old.end : now + y * VideoPlan.MINUTE)
                : sameStart && sameLasts ? old.end
                : start + (sameLasts ? old.end - old.start : y * VideoPlan.MINUTE);
        Set<String> apps = new LinkedHashSet<>(old.apps);
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            if (e.getValue().isChecked()) apps.add(e.getKey());
            else apps.remove(e.getKey());
        }
        VideoPlan wanted = new VideoPlan(start, end, seconds, minutes, every.isChecked(), apps);
        if (!wanted.coversSomething()) {
            toast("Tick at least one app, or every app.");
            return;
        }
        if (end <= start || end <= now) {
            toast("It has to last at least a minute.");
            return;
        }
        if (admin) {
            store(wanted);
            return;
        }
        VideoPlan result = VideoPlan.tightened(old, wanted, now);
        List<String> refused = VideoPlan.loosened(old, wanted, now);
        String keptEnd = s == VideoPlan.State.WAITING && result.end > wanted.end && refused.isEmpty()
                ? "\n\nIt still ends when it was going to: starting sooner doesn't end it sooner." : "";
        new AlertDialog.Builder(this)
                .setTitle(s == VideoPlan.State.NONE ? "Start video blocking?" : "Make it stricter?")
                .setMessage("From " + VideoRule.when(this, result.start) + "\nuntil " + VideoRule.when(this, result.end)
                        + "\n\n" + (result.every ? "Every app" : result.apps.size() + (result.apps.size() == 1 ? " app" : " apps"))
                        + ": closed after " + result.allowedS + " seconds of video"
                        + (result.closedMin == 0 ? "." : ", for " + result.closedMin + (result.closedMin == 1 ? " minute." : " minutes."))
                        + keptEnd
                        + (refused.isEmpty() ? "" : "\n\nNeeds the password, so it stays as it is: " + String.join(", ", refused) + ".")
                        + "\n\nOnly the password holder can cancel or loosen this.")
                .setNegativeButton("Go back", null)
                .setPositiveButton("Save", (d, w) -> store(wanted))
                .show();
    }

    private void store(VideoPlan wanted) {
        List<String> refused = VideoRule.save(this, wanted, admin);
        toast(refused.isEmpty() ? "Saved." : "Saved, except: " + String.join(", ", refused) + " (needs the password).");
        fill();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

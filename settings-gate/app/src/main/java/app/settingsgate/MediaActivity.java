package app.settingsgate;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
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
 * Photos and videos (2.12). Opened from the main screen, anyone can block an app's access; opened
 * from Admin options (right after the password), access can be given back too.
 */
public class MediaActivity extends Activity {
    static final String EXTRA_ADMIN = "admin";

    private boolean admin;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    private LinearLayout list;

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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(admin ? "Photos and videos (password)" : "Photos and videos");
        title.setTextAppearance(android.R.style.TextAppearance_Large);
        root.addView(title);

        TextView help = new TextView(this);
        help.setId(R.id.mediaMode);
        help.setText((admin
                ? "Any change is allowed here. "
                : "Without the password you can only block access. Giving it back needs the "
                        + "password (Admin options › Photos and videos). ")
                + "A ticked app can't see your photos and videos: Settings shows its Photos and "
                + "videos permission greyed out. It can still open Android's photo picker and get "
                + "the photos you pick there. Protected apps aren't listed.");
        help.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(help);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        Button save = new Button(this);
        save.setId(R.id.mediaSave);
        save.setText("Save");
        save.setOnClickListener(v -> save());
        root.addView(save);
        setContentView(scroll);
        build();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (admin) finish();
    }

    private void build() {
        list.removeAllViews();
        boxes.clear();
        if (!Gate.isDeviceOwner(this) || !Gate.hasPassword(this)) {
            TextView t = new TextView(this);
            t.setText("This works once Settings Gate is set up and has a password.");
            list.addView(t);
            return;
        }
        List<String> listed = Media.apps(this);
        List<String> paused = Media.paused(this);
        List<String> apps = Media.candidates(this);
        for (String p : listed) if (!apps.contains(p)) apps.add(p);
        Collections.sort(apps, (a, b) -> {
            boolean la = listed.contains(a), lb = listed.contains(b);
            if (la != lb) return la ? -1 : 1;
            return Limits.label(this, a).compareToIgnoreCase(Limits.label(this, b));
        });
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        for (String p : apps) {
            CheckBox box = new CheckBox(this);
            boolean on = listed.contains(p);
            String state = on
                    ? (paused.contains(p) ? "Blocked. Paused: it has All files access, switch that off in Settings"
                            : Gate.isInstalled(this, p) ? "Blocked" : "Blocked (not installed)")
                    : "Allowed";
            box.setText(Limits.label(this, p) + "\n" + p + "\n" + state);
            box.setChecked(on);
            box.setContentDescription("block photos " + p);
            box.setPadding(0, pad, 0, pad);
            // Without the password a ticked box stays ticked.
            if (on && !admin) box.setEnabled(false);
            list.addView(box);
            boxes.put(p, box);
        }
        if (apps.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("No app asks for photos and videos.");
            list.addView(t);
        }
    }

    private void save() {
        Set<String> before = new LinkedHashSet<>(Media.apps(this));
        Set<String> wanted = new LinkedHashSet<>(before);
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            if (e.getValue().isChecked()) wanted.add(e.getKey());
            else wanted.remove(e.getKey());
        }
        if (wanted.equals(before)) {
            toast("No changes.");
            return;
        }
        if (admin) {
            apply(wanted);
            return;
        }
        List<String> added = new ArrayList<>();
        for (String p : wanted) if (!before.contains(p)) added.add(Limits.label(this, p));
        new AlertDialog.Builder(this)
                .setTitle("Block photos and videos?")
                .setMessage(String.join(", ", added)
                        + ". Only the password holder can give access back.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Block", (d, w) -> apply(wanted))
                .show();
    }

    private void apply(Set<String> wanted) {
        List<String> kept = Media.setApps(this, wanted, admin);
        toast(kept.isEmpty() ? "Saved." : "Saved. Giving access back needs the password.");
        build();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

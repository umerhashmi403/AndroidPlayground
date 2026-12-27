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
 * Photos and videos (2.12) and the photo picker (2.13). Opened from the main screen, anyone can
 * block an app's photo access, have the photo picker paused while an app is open, or switch on the
 * Files picker option; opened from Admin options (right after the password), all of it can be
 * undone too.
 */
public class MediaActivity extends Activity {
    static final String EXTRA_ADMIN = "admin";

    private boolean admin;
    private final Map<String, CheckBox> blockBoxes = new LinkedHashMap<>();
    private final Map<String, CheckBox> pickerBoxes = new LinkedHashMap<>();
    private CheckBox filesBox;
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
        Ui.fit(scroll);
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
                : "Without the password you can only make things stricter. Undoing needs the "
                        + "password (Admin options › Photos and videos). ")
                + "Block photos and videos: the app can't see your photos and videos, and Settings "
                + "shows its permission greyed out. Pause the photo picker while it's open: while "
                + "the app is on screen, Android's photo picker shows \"app paused\" instead, for "
                + "every app (the picker needs no permission, so it's the way around a block). "
                + "Protected apps aren't listed.");
        help.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(help);

        filesBox = new CheckBox(this);
        filesBox.setText("Also pause the Files picker while those apps are open");
        filesBox.setContentDescription("pause files picker");
        root.addView(filesBox);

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
        blockBoxes.clear();
        pickerBoxes.clear();
        if (!Gate.isDeviceOwner(this) || !Gate.hasPassword(this)) {
            TextView t = new TextView(this);
            t.setText("This works once Settings Gate is set up and has a password.");
            list.addView(t);
            filesBox.setEnabled(false);
            return;
        }
        boolean files = Pickers.filesOn(this);
        filesBox.setChecked(files);
        filesBox.setEnabled(admin || !files);
        List<String> blocked = Media.apps(this);
        List<String> pickerApps = Pickers.apps(this);
        List<String> paused = Media.paused(this);
        Set<String> pickers = Pickers.pickerPackages(this);
        List<String> protectedApps = Gate.protectedPackages(this);
        Set<String> all = new LinkedHashSet<>(Media.candidates(this));
        all.addAll(Limits.limitableApps(this));
        all.addAll(blocked);
        all.addAll(pickerApps);
        all.removeAll(pickers);
        all.removeAll(protectedApps);
        all.remove(getPackageName());
        List<String> apps = new ArrayList<>(all);
        Collections.sort(apps, (a, b) -> {
            boolean la = blocked.contains(a) || pickerApps.contains(a);
            boolean lb = blocked.contains(b) || pickerApps.contains(b);
            if (la != lb) return la ? -1 : 1;
            return Limits.label(this, a).compareToIgnoreCase(Limits.label(this, b));
        });
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        for (String p : apps) {
            TextView name = new TextView(this);
            String state = paused.contains(p) ? "\nPaused: it has All files access, switch that off in Settings"
                    : Gate.isInstalled(this, p) ? "" : "\n(not installed)";
            name.setText(Limits.label(this, p) + "\n" + p + state);
            name.setPadding(0, pad, 0, 0);
            list.addView(name);
            boolean asks = !Media.requested(this, p).isEmpty() || blocked.contains(p);
            if (asks) {
                CheckBox b = new CheckBox(this);
                boolean on = blocked.contains(p);
                b.setText("Block photos and videos");
                b.setChecked(on);
                b.setContentDescription("block photos " + p);
                if (on && !admin) b.setEnabled(false); // without the password a ticked box stays ticked
                list.addView(b);
                blockBoxes.put(p, b);
            }
            CheckBox k = new CheckBox(this);
            boolean onK = pickerApps.contains(p);
            k.setText("Pause the photo picker while it's open");
            k.setChecked(onK);
            k.setContentDescription("pause picker " + p);
            if (onK && !admin) k.setEnabled(false);
            k.setPadding(0, 0, 0, pad);
            list.addView(k);
            pickerBoxes.put(p, k);
        }
    }

    private void save() {
        Set<String> blockBefore = new LinkedHashSet<>(Media.apps(this));
        Set<String> blockWanted = wanted(blockBefore, blockBoxes);
        Set<String> pickBefore = new LinkedHashSet<>(Pickers.apps(this));
        Set<String> pickWanted = wanted(pickBefore, pickerBoxes);
        boolean filesBefore = Pickers.filesOn(this);
        boolean filesWanted = filesBox.isChecked();
        if (blockWanted.equals(blockBefore) && pickWanted.equals(pickBefore) && filesWanted == filesBefore) {
            toast("No changes.");
            return;
        }
        if (admin) {
            apply(blockWanted, pickWanted, filesWanted);
            return;
        }
        List<String> lines = new ArrayList<>();
        for (String p : blockWanted) if (!blockBefore.contains(p)) lines.add("Block photos and videos: " + Limits.label(this, p));
        for (String p : pickWanted) if (!pickBefore.contains(p)) lines.add("Photo picker paused while open: " + Limits.label(this, p));
        if (filesWanted && !filesBefore) lines.add("The Files picker too");
        new AlertDialog.Builder(this)
                .setTitle("Make this stricter?")
                .setMessage(String.join("\n", lines) + "\n\nOnly the password holder can undo this.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Block", (d, w) -> apply(blockWanted, pickWanted, filesWanted))
                .show();
    }

    private static Set<String> wanted(Set<String> before, Map<String, CheckBox> boxes) {
        Set<String> out = new LinkedHashSet<>(before);
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            if (e.getValue().isChecked()) out.add(e.getKey());
            else out.remove(e.getKey());
        }
        return out;
    }

    private void apply(Set<String> block, Set<String> pick, boolean files) {
        List<String> kept = new ArrayList<>(Pickers.save(this, pick, files, admin));
        kept.addAll(Media.setApps(this, block, admin));
        toast(kept.isEmpty() ? "Saved." : "Saved. Undoing needs the password.");
        build();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

package app.settingsgate;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Saves the settings to a file and imports them from one (2.15). Anyone can save, open a file and see
 * what it would change; the password is asked for at the button that imports, so there's no
 * password-holder screen that has to stay open behind the file picker. What gets imported is what
 * was shown: the file is read once, and if the phone changed in the meantime it's shown again.
 */
public class SettingsFileActivity extends Activity {
    private static final int PICK = 1;
    /** Changes that make nothing looser; the ones that do are always all listed. */
    private static final int MAX_LISTED = 80;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView info, preview;
    private CheckBox keep, leaveOff;
    private EditText password;
    private Button save, open, doImport;

    private SettingsFile.Opened opened;
    private String fileName = "";
    private SettingsImport.Prepared shown;
    private String shownText = "";
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(this);
        Ui.fit(scroll);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        text(root, "Save settings").setTextAppearance(android.R.style.TextAppearance_Large);
        text(root, "Writes everything set in Settings Gate to a text file in Downloads: protected apps and what "
                + "they're expected to keep, protections and rules, daily limits, blocked sites, photos and "
                + "videos, and video blocking. Not in it: the password, reset protection, today's used time, "
                + "and anything given in Android's own Settings. A factory reset wipes Downloads, so keep a "
                + "copy somewhere else.");
        save = button(root, R.id.fileSave, "Save settings to a file", this::save);

        TextView t = text(root, "Import settings");
        t.setTextAppearance(android.R.style.TextAppearance_Large);
        t.setPadding(0, pad * 2, 0, 0);
        text(root, "Opening a file only shows what it would change. Importing it needs the password.");
        open = button(root, R.id.fileOpen, "Open a settings file", this::pick);
        info = text(root, "");
        info.setId(R.id.fileInfo);
        keep = box(root, R.id.fileKeep, "Keep whatever is stricter on the phone now (only add from the file)", false);
        leaveOff = box(root, R.id.fileLeaveOff, "", true);
        preview = text(root, "");
        preview.setId(R.id.filePreview);
        password = new EditText(this);
        password.setId(R.id.filePassword);
        password.setHint("Password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        password.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        root.addView(password);
        doImport = button(root, R.id.fileImport, "Import these settings", this::confirm);
        setContentView(scroll);
        refresh();
    }

    private TextView text(LinearLayout root, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(0, (int) (6 * getResources().getDisplayMetrics().density), 0, 0);
        root.addView(t);
        return t;
    }

    private Button button(LinearLayout root, int id, String label, Runnable r) {
        Button b = new Button(this);
        b.setId(id);
        b.setAllCaps(false);
        b.setText(label);
        b.setOnClickListener(v -> r.run());
        root.addView(b);
        return b;
    }

    private CheckBox box(LinearLayout root, int id, String label, boolean on) {
        CheckBox b = new CheckBox(this);
        b.setId(id);
        b.setText(label);
        b.setChecked(on);
        b.setOnCheckedChangeListener((v, now) -> prepare(null));
        root.addView(b);
        return b;
    }

    @Override
    protected void onPause() {
        super.onPause();
        password.setText("");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bg.shutdown();
    }

    // ---- saving ------------------------------------------------------------------------------

    private void save() {
        if (!Gate.isDeviceOwner(this) || !Gate.hasPassword(this)) {
            toast("There's nothing to save until Settings Gate is set up and has a password.");
            return;
        }
        run(() -> {
            Uri uri = SettingsImport.save(getApplicationContext());
            return () -> {
                if (uri == null) {
                    toast("Couldn't save the file.");
                    return;
                }
                toast("Saved to Downloads.");
                try {
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Keep a copy off the phone"));
                } catch (RuntimeException ignored) {
                }
            };
        });
    }

    // ---- opening -----------------------------------------------------------------------------

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:Download"));
        try {
            startActivityForResult(i, PICK);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Couldn't open the file picker.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        run(() -> {
            String name = nameOf(uri);
            SettingsFile.Opened o = SettingsImport.open(getApplicationContext(), uri);
            return () -> {
                fileName = name;
                opened = o;
                shown = null;
                shownText = "";
                keep.setOnCheckedChangeListener(null);
                keep.setChecked(false);
                keep.setOnCheckedChangeListener((v, now) -> prepare(null));
                if (o.error == null) prepare(null);
            };
        });
    }

    private String nameOf(Uri uri) {
        try (Cursor q = getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return SettingsFile.clean(q.getString(0), 80);
        } catch (RuntimeException ignored) {
        }
        return "the file";
    }

    /** Works out what the open file would change now. {@code say}: shown with it, if not null. */
    private void prepare(String say) {
        if (opened == null || opened.settings == null) return;
        boolean k = keep.isChecked(), l = leaveOff.isChecked();
        run(() -> {
            SettingsImport.Prepared p = SettingsImport.prepare(getApplicationContext(), opened.settings, k, l);
            return () -> {
                shown = p;
                if (say != null) toast(say);
            };
        });
    }

    private void refresh() {
        boolean ready = opened != null && opened.settings != null && shown != null;
        save.setEnabled(!busy);
        open.setEnabled(!busy);
        keep.setEnabled(!busy);
        leaveOff.setEnabled(!busy);
        int see = ready ? android.view.View.VISIBLE : android.view.View.GONE;
        for (android.view.View v : new android.view.View[] {keep, preview, password, doImport}) v.setVisibility(see);
        leaveOff.setVisibility(ready && !shown.off.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
        if (opened == null) {
            info.setText("");
            return;
        }
        if (opened.error != null) {
            info.setText(fileName + "\n" + opened.error);
            info.setTextColor(getColor(R.color.danger));
            return;
        }
        SettingsFile.Seal seal = opened.seal(Gate.fileKey(this, false));
        StringBuilder b = new StringBuilder(fileName);
        if (!opened.about.isEmpty()) b.append("\nThe file says: ").append(String.join("; ", opened.about)).append('.');
        switch (seal) {
            case INTACT:
                b.append("\nSaved by this Settings Gate, and unchanged since.");
                break;
            case CHANGED:
                b.append("\n⚠ This file was changed after Settings Gate saved it.");
                break;
            case ELSEWHERE:
                b.append("\n⚠ Saved on another phone, or before this one was set up again. There's no telling "
                        + "whether it was changed since.");
                break;
            default:
                b.append("\n⚠ This file has no seal: it was cut short or edited.");
        }
        info.setText(b);
        info.setTextColor(getColor(seal == SettingsFile.Seal.INTACT ? R.color.ok : R.color.danger));
        if (!ready) return;
        if (!shown.off.isEmpty()) {
            StringBuilder o = new StringBuilder("Don't expect what's off right now (otherwise the lockdown starts "
                    + "once Settings is locked): ");
            for (int i = 0; i < shown.off.size(); i++) {
                String item = shown.off.get(i);
                o.append(i == 0 ? "" : "; ").append(Gate.itemLabel(item)).append(", ").append(Gate.itemPackage(item));
            }
            leaveOff.setText(o);
        }
        CharSequence text = describe(shown);
        shownText = text.toString();
        preview.setText(text);
        doImport.setEnabled(!busy && !shown.changes.isEmpty());
        password.setEnabled(!busy && !shown.changes.isEmpty());
    }

    private CharSequence describe(SettingsImport.Prepared p) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (p.changes.isEmpty()) {
            b.append("Nothing would change: the phone already has these settings.");
        }
        int check = p.toCheck();
        if (check > 0) {
            heading(b, "Check these " + check + ": they make something looser, or free an app from other rules");
            for (SettingsFile.Change ch : p.changes) {
                if (!ch.check) continue;
                int at = b.length();
                b.append("\n⚠ ").append(ch.text);
                b.setSpan(new ForegroundColorSpan(getColor(R.color.danger)), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        int rest = p.changes.size() - check, listed = 0;
        if (rest > 0) {
            heading(b, (check > 0 ? "Other changes (" : "Changes (") + rest + ")");
            for (SettingsFile.Change ch : p.changes) {
                if (ch.check) continue;
                if (listed++ == MAX_LISTED) {
                    b.append("\n… and ").append(Integer.toString(rest - MAX_LISTED)).append(" more");
                    break;
                }
                b.append("\n• ").append(ch.text);
            }
        }
        if (!p.notes.isEmpty() || !opened.ignored.isEmpty()) {
            heading(b, "Good to know");
            for (String n : p.notes) b.append("\n• ").append(n);
            if (!opened.ignored.isEmpty()) {
                int n = opened.ignored.size();
                b.append("\n• ").append(Integer.toString(n)).append(n == 1 ? " line makes" : " lines make")
                        .append(" no sense to this version and ").append(n == 1 ? "is" : "are").append(" left out: ")
                        .append(String.join("; ", opened.ignored.subList(0, Math.min(5, n)))).append(n > 5 ? "; …" : "");
            }
        }
        return b;
    }

    private static void heading(SpannableStringBuilder b, String s) {
        if (b.length() > 0) b.append("\n\n");
        int at = b.length();
        b.append(s);
        b.setSpan(new StyleSpan(Typeface.BOLD), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // ---- importing ---------------------------------------------------------------------------

    private void confirm() {
        if (!Gate.isDeviceOwner(this) || !Gate.hasPassword(this)) {
            toast("Set Settings Gate up and give it a password first.");
            return;
        }
        if (Gate.inLockdown(this)) {
            toast("The phone is locked down. End the lockdown first.");
            return;
        }
        Editable e = password.getText();
        if (e.length() == 0) {
            toast("Enter the password.");
            return;
        }
        char[] pw = new char[e.length()];
        e.getChars(0, e.length(), pw, 0);
        password.setText("");
        boolean k = keep.isChecked(), l = leaveOff.isChecked();
        String agreed = shownText;
        Context app = getApplicationContext();
        run(() -> {
            Gate.Verdict v = Gate.verify(app, pw);
            Arrays.fill(pw, '\0');
            if (v != Gate.Verdict.OK) {
                return () -> toast(v == Gate.Verdict.WRONG ? "Wrong password." : v == Gate.Verdict.LOCKED_OUT
                        ? "Too many wrong passwords. Wait and try again."
                        : "Something went wrong checking the password.");
            }
            SettingsImport.Prepared p = SettingsImport.prepare(app, opened.settings, k, l);
            if (!describe(p).toString().equals(agreed)) {
                return () -> {
                    shown = p;
                    toast("Something on the phone changed. Check the list again, then enter the password again.");
                };
            }
            if (Gate.inLockdown(app)) return () -> toast("The phone is locked down. End the lockdown first.");
            SettingsImport.apply(app, p, fileName);
            return () -> prepare("Imported.");
        });
    }

    /** Work off the main thread, then its result on it. One thing at a time. */
    private interface Work {
        Runnable run();
    }

    private void run(Work w) {
        busy = true;
        refresh();
        bg.execute(() -> {
            Runnable r;
            try {
                r = w.run();
            } catch (RuntimeException e) {
                android.util.Log.e(Gate.TAG, "settings file", e);
                r = () -> toast("Something went wrong.");
            }
            Runnable done = r;
            ui.post(() -> {
                if (isDestroyed()) return;
                busy = false;
                done.run();
                refresh();
            });
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

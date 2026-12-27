package app.pavlokguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Small helpers for building the screens in code. */
final class Ui {
    interface Text { void got(String s); }
    interface Flag { void got(boolean b); }

    final Activity a;
    LinearLayout root;

    Ui(Activity a) { this.a = a; }

    int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }
    int color(int id) { return a.getColor(id); }

    /** Starts a new screen. */
    void screen(String title, Runnable back) {
        ScrollView s = new ScrollView(a);
        s.setFillViewport(true);
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(28));
        s.addView(root);
        a.setContentView(s);
        if (back != null) button("‹ Back", false, back);
        TextView t = text(title, 24, R.color.text);
        t.setPadding(0, dp(6), 0, dp(6));
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color(R.color.card));
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams p = wide();
        p.topMargin = dp(10);
        root.addView(c, p);
        return c;
    }

    static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    TextView text(String s, int sp, int color) { return text(root, s, sp, color); }

    TextView text(LinearLayout in, String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color(color));
        t.setLineSpacing(dp(2), 1);
        LinearLayout.LayoutParams p = wide();
        p.topMargin = dp(4);
        in.addView(t, p);
        return t;
    }

    Button button(String s, boolean strong, Runnable r) { return button(root, s, strong, r); }

    Button button(LinearLayout in, String s, boolean strong, Runnable r) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setMinHeight(dp(50));
        b.setTextColor(color(strong ? R.color.bg : R.color.text));
        b.setBackgroundTintList(ColorStateList.valueOf(color(strong ? R.color.accent : in == root ? R.color.card : R.color.inner)));
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = wide();
        p.topMargin = dp(8);
        in.addView(b, p);
        return b;
    }

    EditText field(LinearLayout in, String label, String value, boolean number) {
        TextView l = text(in, label, 14, R.color.dim);
        l.setPadding(0, dp(6), 0, 0);
        EditText e = new EditText(a);
        e.setText(value);
        e.setTextColor(color(R.color.text));
        e.setSingleLine();
        e.setContentDescription(label);
        e.setInputType(number ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.addView(e, wide());
        return e;
    }

    CheckBox check(LinearLayout in, String s, boolean on, Flag f) {
        CheckBox c = new CheckBox(a);
        c.setText(s);
        c.setTextSize(16);
        c.setMinHeight(dp(44));
        c.setTextColor(color(R.color.text));
        c.setChecked(on);
        c.setOnCheckedChangeListener((v, b) -> f.got(b));
        in.addView(c, wide());
        return c;
    }

    void password(String title, String message, Text f) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setContentDescription("Password");
        LinearLayout box = new LinearLayout(a);
        box.setPadding(dp(22), dp(8), dp(22), 0);
        box.addView(e, wide());
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setMessage(message).setView(box)
                .setPositiveButton("OK", (x, y) -> f.got(e.getText().toString()))
                .setNegativeButton("Cancel", null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
    }

    void ask(String title, String message, String yes, Runnable r) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(message)
                .setPositiveButton(yes, (x, y) -> r.run()).setNegativeButton("Cancel", null).show();
    }

    void say(String s) { new AlertDialog.Builder(a).setMessage(s).setPositiveButton("OK", null).show(); }

    static int number(EditText e, int lo, int hi, int otherwise) {
        try {
            return Cfg.clamp(Integer.parseInt(e.getText().toString().trim()), lo, hi);
        } catch (NumberFormatException x) {
            return otherwise;
        }
    }

    static void gone(View v, boolean gone) { v.setVisibility(gone ? View.GONE : View.VISIBLE); }
}

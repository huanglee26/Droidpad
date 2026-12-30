package io.github.padlink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/** Chooses which key or mouse action each controller button sends. One set per game, if the user likes. */
public class KeyBindActivity extends Activity {
    private static final int INK = Color.parseColor("#F4F6FA"), SOFT = Color.parseColor("#B9C2D3");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#59647A");
    private static final int ACCENT = Color.parseColor("#F2B84B"), DARK = Color.parseColor("#12151C");

    private static final int[] ORDER = {PadState.SOUTH, PadState.EAST, PadState.WEST, PadState.NORTH, PadState.L1, PadState.R1,
            PadState.L2, PadState.R2, PadState.UP, PadState.DOWN, PadState.LEFT, PadState.RIGHT, PadState.L3, PadState.R3,
            PadState.SELECT, PadState.START, PadState.HOME, PadState.EXTRA};
    private static final String[][] NAMES = {
            {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "D-pad up", "D-pad down", "D-pad left", "D-pad right",
                    "Left stick click", "Right stick click", "View", "Menu", "Xbox button", ""},
            {"Cross", "Circle", "Square", "Triangle", "L1", "R1", "L2", "R2", "D-pad up", "D-pad down", "D-pad left",
                    "D-pad right", "L3", "R3", "Share", "Options", "PS button", "PAD"},
            {"B", "A", "Y", "X", "L", "R", "ZL", "ZR", "D-pad up", "D-pad down", "D-pad left", "D-pad right",
                    "Left stick click", "Right stick click", "Minus", "Plus", "Home", "Capture"}};

    private SharedPreferences prefs;
    private LinearLayout page;
    private List<KeyBinds> all;
    private int now;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        all = KeyBinds.load(prefs);
        now = KeyBinds.chosen(prefs, all);
        page = column();
        page.setPadding(dp(20), dp(20), dp(20), dp(28));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        show();
    }

    private void changed() {
        KeyBinds.store(prefs, all, now);
        show();
    }

    private void show() {
        page.removeAllViews();
        KeyBinds b = all.get(now);
        page.addView(label("Keyboard keys", 28, INK));
        page.addView(label("Changes are saved as you make them.", 14, SOFT));

        page.addView(heading("Set"));
        for (int i = 0; i < all.size(); i++) {
            int index = i;
            page.addView(button(all.get(i).name, i == now, () -> { now = index; changed(); }), below(i == 0 ? 0 : 8));
        }
        LinearLayout edit = new LinearLayout(this);
        addTo(edit, button("New", false, () -> askName("New set", "", this::add)));
        addTo(edit, button("Rename", false, () -> askName("Rename", b.name, n -> { b.name = n; changed(); })));
        if (all.size() > 1) addTo(edit, button("Delete", false, () -> new AlertDialog.Builder(this)
                .setTitle("Delete " + b.name + "?")
                .setPositiveButton("Delete", (d, i) -> { all.remove(now); KeyBinds.deleted(prefs, now); now = Math.max(0, now - 1); changed(); })
                .setNegativeButton("Cancel", null).show()));
        page.addView(edit, below(12));

        String[] sticks = {"WASD", "Arrows", "Mouse", "Off"};
        page.addView(heading("Left stick"));
        page.addView(choices(sticks, b.left, i -> { b.left = i; changed(); }));
        page.addView(heading("Right stick"));
        page.addView(choices(sticks, b.right, i -> { b.right = i; changed(); }));
        if (b.left == KeyBinds.MOUSE || b.right == KeyBinds.MOUSE) {
            page.addView(heading("Mouse speed"));
            page.addView(choices(new String[]{"Low", "Medium", "High"}, b.speed, i -> { b.speed = i; changed(); }));
        }

        page.addView(heading("Buttons"));
        page.addView(label("Tap one to change it.", 14, SOFT));
        String[] names = NAMES[Math.max(0, Math.min(2, prefs.getInt("layout", 0)))];
        for (int i = 0; i < ORDER.length; i++) {
            if (names[i].isEmpty()) continue;
            int mask = ORDER[i];
            String name = names[i], key = KeyBinds.nameOf(b.get(mask));
            page.addView(button(name + "   →   " + (key.isEmpty() ? "Nothing" : key), false, () -> pick(name, mask)), below(8));
        }
    }

    private void add(String name) {
        KeyBinds fresh = KeyBinds.parse(all.get(now).format()).get(0);   // starts as a copy of the one on screen
        fresh.name = name;
        all.add(fresh);
        now = all.size() - 1;
        changed();
    }

    private interface Named { void at(String name); }

    private void askName(String title, String old, Named then) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setSingleLine(true);
        e.setText(old);
        e.setHint("Such as the game's name");
        new AlertDialog.Builder(this).setTitle(title).setView(e)
                .setPositiveButton("Save", (d, i) -> {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) then.at(n);
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Every key and mouse action, in groups. */
    private void pick(String button, int mask) {
        LinearLayout list = column();
        list.setPadding(dp(16), dp(8), dp(16), dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog[] open = {null};
        int current = all.get(now).get(mask);
        list.addView(button("Nothing", current == KeyBinds.NONE, () -> choose(open[0], mask, KeyBinds.NONE)));
        for (Object[] group : KeyBinds.CHOICES) {
            list.addView(heading((String) group[0]));
            int across = group[0].equals("Letters") || group[0].equals("Numbers") ? 5 : 3, count = (group.length - 1) / 2;
            for (int first = 0; first < count; first += across) {
                LinearLayout row = new LinearLayout(this);
                for (int i = first; i < first + across; i++) {
                    if (i >= count) { addTo(row, label("", 16, INK)); continue; }   // keeps the columns lined up
                    int code = (Integer) group[2 + 2 * i];
                    addTo(row, button((String) group[1 + 2 * i], code == current, () -> choose(open[0], mask, code)));
                }
                list.addView(row, below(first == 0 ? 0 : 8));
            }
        }
        open[0] = new AlertDialog.Builder(this).setTitle(button + " sends").setView(scroll)
                .setNegativeButton("Cancel", null).show();
    }

    private void choose(AlertDialog open, int mask, int code) {
        if (open != null) open.dismiss();
        all.get(now).put(mask, code);
        changed();
    }

    // ---- small view helpers ----

    private interface Pick { void at(int index); }

    private LinearLayout choices(String[] names, int on, Pick pick) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < names.length; i++) {
            int index = i;
            addTo(row, button(names[i], i == on, () -> pick.at(index)));
        }
        return row;
    }

    private void addTo(LinearLayout row, TextView t) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(52), 1);
        if (row.getChildCount() > 0) p.setMarginStart(dp(8));
        row.addView(t, p);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String text, int size, int color) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (size > 14) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView heading(String text) {
        TextView t = label(text, 16, INK);
        t.setPadding(0, dp(22), 0, dp(10));
        return t;
    }

    private TextView button(String text, boolean on, Runnable tap) {
        TextView t = label(text, 16, on ? DARK : INK);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        t.setPadding(dp(6), dp(8), dp(6), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? ACCENT : CARD); g.setCornerRadius(dp(12)); g.setStroke(dp(1), on ? ACCENT : EDGE);
        t.setBackground(g);
        t.setSelected(on);
        t.setClickable(true); t.setFocusable(true);
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    private LinearLayout.LayoutParams below(int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(gap);
        return p;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}

package io.github.padlink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Says what the app does, and picks where to start. Opens by itself once. */
public class WelcomeActivity extends Activity {
    private static final int INK = Color.parseColor("#F4F6FA"), SOFT = Color.parseColor("#B9C2D3");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#59647A");
    private static final int ACCENT = Color.parseColor("#F2B84B"), DARK = Color.parseColor("#12151C");

    private SharedPreferences prefs;
    private LinearLayout page;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        prefs.edit().putBoolean("welcomed", true).apply();
        page = column();
        page.setPadding(dp(20), dp(24), dp(20), dp(28));

        page.addView(label("Welcome to PadLink", 28, INK, true));
        page.addView(label("PadLink turns your phone into a game controller. It can also pass on a real controller that is connected "
                + "to your phone.", 16, SOFT, false), below(8));

        page.addView(label("What do you want to play on?", 18, INK, true), below(24));
        // The numbers are the "Connect with" choices on the main screen.
        way(0, "A Windows PC, over Wi-Fi", "Games see an Xbox controller. Your phone is also a mouse and keyboard, and its buttons can press "
                + "keyboard keys for games without controller support. Needs PadLink-PC.exe on the PC.");
        way(1, "Another device, over Bluetooth", "For Android phones, Android TV and PCs. No Wi-Fi needed.");
        way(2, "This phone", "Play phone games with a real controller or touch controls. Screen taps also work in games without controller "
                + "support. Needs the free Shizuku app; a guide helps you set it up.");

        page.addView(label("Good to know", 18, INK, true), below(28));
        point("Xbox, PlayStation and Switch layouts, with eight game types. No-look is made for AR glasses.");
        point("You can move and resize every button.");
        point("The slider button at the top of the controller changes these while you play.");
        point("Turn the phone to aim, if it has a gyroscope.");
        point("Friends can join your PC with a guest PIN.");
        point("Consoles aren't supported.");
        page.addView(button("Look around first", CARD, INK, this::finish), below(24));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
    }

    private void way(int link, String title, String text) {
        LinearLayout card = column();
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD); g.setCornerRadius(dp(14)); g.setStroke(dp(1), EDGE);
        card.setBackground(g);
        card.addView(label(title, 17, INK, true));
        card.addView(label(text, 15, SOFT, false), below(6));
        card.addView(button("Choose this", ACCENT, DARK, () -> {
            prefs.edit().putInt("link", link).apply();
            finish();
        }), below(12));
        page.addView(card, below(12));
    }

    private void point(String text) { page.addView(label("\u2022  " + text, 15, SOFT, false), below(8)); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String text, int back, int ink, Runnable tap) {
        TextView t = label(text, 16, ink, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        GradientDrawable g = new GradientDrawable();
        g.setColor(back); g.setCornerRadius(dp(12)); g.setStroke(dp(1), back == CARD ? EDGE : back);
        t.setBackground(g);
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

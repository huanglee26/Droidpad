package io.github.padlink;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import rikka.shizuku.Shizuku;

/** Walks through setting up Shizuku, and shows which steps are done. */
public class ShizukuGuideActivity extends Activity {
    private static final int INK = Color.parseColor("#F4F6FA"), SOFT = Color.parseColor("#B9C2D3");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#59647A");
    private static final int ACCENT = Color.parseColor("#F2B84B"), DARK = Color.parseColor("#12151C"), GOOD = Color.parseColor("#7CE0A3");
    private static final String SHIZUKU = "moe.shizuku.privileged.api";

    private LinearLayout page;
    private final Shizuku.OnRequestPermissionResultListener answer = (code, result) -> show();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        page = column();
        page.setPadding(dp(20), dp(20), dp(20), dp(28));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        Shizuku.addRequestPermissionResultListener(answer);
    }

    @Override protected void onResume() { super.onResume(); show(); }

    // Also after the notification shade or a question closes
    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if (focus) show(); }

    @Override protected void onDestroy() {
        super.onDestroy();
        Shizuku.removeRequestPermissionResultListener(answer);
    }

    private ShizukuSteps.Phone phone() {
        ShizukuSteps.Phone p = new ShizukuSteps.Phone();
        p.maker = Build.MANUFACTURER + " " + Build.BRAND;
        p.android = Build.VERSION.SDK_INT >= 33 ? 13 : Build.VERSION.SDK_INT >= 31 ? 12 : Build.VERSION.SDK_INT >= 30 ? 11
                : Build.VERSION.SDK_INT == 29 ? 10 : 9;   // 13 stands for everything newer
        try { getPackageManager().getPackageInfo(SHIZUKU, 0); p.installed = true; }
        catch (PackageManager.NameNotFoundException missing) { /* not yet */ }
        p.developer = Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0;
        p.running = Shizuku.pingBinder() && !Shizuku.isPreV11();
        try { p.allowed = p.running && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (RuntimeException stopped) { p.running = false; }
        p.overlay = Settings.canDrawOverlays(this);
        return p;
    }

    private void show() {
        ShizukuSteps.Phone p = phone();
        List<ShizukuSteps.Step> all = ShizukuSteps.list(p);
        int next = ShizukuSteps.next(all);
        page.removeAllViews();
        page.addView(label("Set up Shizuku", 28, INK, true));
        page.addView(label(next < 0 ? "Everything is ready."
                : "Shizuku is a free helper that lets PadLink press buttons in games, without root. Setting it up takes a few minutes, once. "
                + "Come back here after each step.", 15, next < 0 ? GOOD : SOFT, false), below(8));
        if (next < 0) page.addView(button("Back to PadLink", true, this::finish), below(16));

        for (int i = 0; i < all.size(); i++) {
            ShizukuSteps.Step s = all.get(i);
            boolean done = Boolean.TRUE.equals(s.done), now = i == next;
            LinearLayout card = column();
            card.setPadding(dp(16), dp(14), dp(16), dp(16));
            GradientDrawable g = new GradientDrawable();
            g.setColor(done ? DARK : CARD); g.setCornerRadius(dp(14)); g.setStroke(dp(now ? 2 : 1), now ? ACCENT : done ? CARD : EDGE);
            card.setBackground(g);
            card.addView(label((i + 1) + ". " + s.title + (done ? "  \u2713 Done" : ""), 17, done ? GOOD : INK, true));
            if (!done) {
                card.addView(label(s.text, 15, SOFT, false), below(6));
                if (!s.button.isEmpty()) card.addView(button(s.button, now, () -> go(s.go)), below(12));
            }
            page.addView(card, below(12));
        }

        page.addView(heading("After the phone restarts"));
        page.addView(label(ShizukuSteps.restart(p), 15, SOFT, false));
        page.addView(heading("If something doesn't work"));
        page.addView(label(ShizukuSteps.trouble(p), 15, SOFT, false));
        page.addView(heading("When you're done playing"));
        page.addView(label("Debugging gives apps you approve more access to your phone. Only allow apps you trust in Shizuku. You can switch "
                + "Wireless debugging off again" + (p.samsung() ? " and Auto Blocker back on" : "") + "; then start Shizuku again next time.", 15, SOFT, false));
    }

    private void go(ShizukuSteps.Go where) {
        switch (where) {
            case STORE:
                if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + SHIZUKU))))
                    open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
                break;
            case SECURITY: settings(Settings.ACTION_SECURITY_SETTINGS); break;
            case ABOUT: settings(Settings.ACTION_DEVICE_INFO_SETTINGS); break;
            case DEVELOPER:
                if (!open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
                    Toast.makeText(this, "Turn on Developer options first.", Toast.LENGTH_LONG).show();
                break;
            case SHIZUKU:
                Intent app = getPackageManager().getLaunchIntentForPackage(SHIZUKU);
                if (app == null || !open(app)) Toast.makeText(this, "Install Shizuku first.", Toast.LENGTH_LONG).show();
                break;
            case ALLOW:
                try {
                    if (Shizuku.shouldShowRequestPermissionRationale())
                        Toast.makeText(this, "It was refused before. Open Shizuku and allow PadLink under authorized applications.", Toast.LENGTH_LONG).show();
                    else Shizuku.requestPermission(1);
                } catch (RuntimeException stopped) { show(); }
                break;
            case OVERLAY:
                open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                break;
            default:
        }
    }

    /** Some phones lack a page, so the main settings are the fallback. */
    private void settings(String page) { if (!open(new Intent(page))) open(new Intent(Settings.ACTION_SETTINGS)); }

    private boolean open(Intent i) {
        try { startActivity(i); return true; }
        catch (RuntimeException missing) { return false; }
    }

    // ---- small view helpers ----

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

    private TextView heading(String text) {
        TextView t = label(text, 17, INK, true);
        t.setPadding(0, dp(24), 0, dp(8));
        return t;
    }

    private TextView button(String text, boolean strong, Runnable tap) {
        TextView t = label(text, 16, strong ? DARK : INK, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        GradientDrawable g = new GradientDrawable();
        g.setColor(strong ? ACCENT : CARD); g.setCornerRadius(dp(12)); g.setStroke(dp(1), strong ? ACCENT : EDGE);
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

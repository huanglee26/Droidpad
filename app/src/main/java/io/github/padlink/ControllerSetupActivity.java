package io.github.padlink;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Asks for each button in turn and remembers what the controller sends. */
public class ControllerSetupActivity extends Activity {
    private static final String[] ASK = {
            "Press A\n(bottom button)", "Press B\n(right button)", "Press X\n(left button)", "Press Y\n(top button)",
            "Press LB\n(upper left shoulder)", "Press RB\n(upper right shoulder)",
            "Pull LT all the way\n(lower left trigger)", "Pull RT all the way\n(lower right trigger)",
            "Press View\n(Select or Share)", "Press Menu\n(Start or Options)", "Press the Xbox or Home button",
            "Click the left stick", "Click the right stick",
            "Push the right stick\nto the right", "Push the right stick\ndown"};

    private final Learner learner = new Learner();
    private InputDevice device;
    private TextView title, prompt, count, skip;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(28), dp(20), dp(28));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        title = text(15, "#B9C2D3", false);
        count = text(15, "#B9C2D3", false);
        prompt = text(26, "#F4F6FA", true);
        prompt.setGravity(Gravity.CENTER);
        prompt.setMinHeight(dp(180));
        page.addView(title);
        page.addView(count);
        page.addView(prompt);
        skip = button("Skip, my controller doesn't have it", "#262C38", "#F4F6FA");
        skip.setOnClickListener(v -> { if (learner.done()) save(); else { learner.skip(); show(); } });
        page.addView(skip, below());
        TextView again = button("Start over", "#262C38", "#F4F6FA");
        again.setOnClickListener(v -> { learner.restart(); show(); });
        page.addView(again, below());
        TextView automatic = button("Use automatic buttons", "#262C38", "#F4F6FA");
        automatic.setOnClickListener(v -> {
            if (device != null) getSharedPreferences("padlink", MODE_PRIVATE).edit()
                    .putString(ControllerInput.prefKey(device), "").apply();
            finish();
        });
        page.addView(automatic, below());
        setContentView(scroll);
        java.util.List<InputDevice> found = ControllerInput.connected();
        if (!found.isEmpty()) device = found.get(0);
        show();
    }

    private void show() {
        title.setText(device == null ? "Press any button on your controller to begin" : device.getName());
        boolean done = learner.done();
        count.setText(done ? "" : "Step " + (learner.step + 1) + " of " + ControllerMap.STEPS);
        prompt.setText(done ? "All set" : ASK[learner.step]);
        skip.setText(done ? "Save" : "Skip, my controller doesn't have it");
        skip.setBackground(box(done ? "#F2B84B" : "#262C38"));
        skip.setTextColor(Color.parseColor(done ? "#12151C" : "#F4F6FA"));
    }

    private void save() {
        if (device != null) getSharedPreferences("padlink", MODE_PRIVATE).edit()
                .putString(ControllerInput.prefKey(device), learner.map.format()).apply();
        finish();
    }

    /** Learn from one controller at a time. */
    private boolean accept(InputDevice d) {
        if (device == null || InputDevice.getDevice(device.getId()) == null) { device = d; show(); }
        return device.getId() == d.getId();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (!ControllerInput.isController(e.getDevice()) || code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(e);
        if (accept(e.getDevice()) && e.getRepeatCount() == 0
                && learner.key(code, e.getAction() == KeyEvent.ACTION_DOWN)) show();
        return true;
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK || e.getDevice() == null)
            return super.dispatchGenericMotionEvent(e);
        if (!accept(e.getDevice())) return true;
        float[] axes = new float[ControllerMap.AXES];
        for (InputDevice.MotionRange r : device.getMotionRanges())
            if (r.getAxis() < axes.length) axes[r.getAxis()] = e.getAxisValue(r.getAxis());
        if (learner.motion(axes)) show();
        return true;
    }

    private TextView text(int size, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String label, String fill, String ink) {
        TextView t = text(16, ink, true);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.setBackground(box(fill));
        t.setClickable(true);
        return t;
    }

    private GradientDrawable box(String fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(fill));
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), Color.parseColor("#59647A"));
        return g;
    }

    private LinearLayout.LayoutParams below() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(10);
        return p;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}

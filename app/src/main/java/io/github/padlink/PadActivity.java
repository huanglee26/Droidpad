package io.github.padlink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/** Full-screen controller. */
public class PadActivity extends Activity implements Link.Listener {
    private PadView pad;
    private Vibrator vibrator;
    private boolean rumble;
    private long lastBack;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Link.current == null) { finish(); return; }
        SharedPreferences prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        rumble = prefs.getBoolean("haptics", true);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        pad = new PadView(this, prefs.getInt("layout", PadLayout.XBOX),
                prefs.getBoolean("analog", false), rumble, prefs.getBoolean("mouse", true),
                s -> { if (Link.current != null) Link.current.update(s); });
        setContentView(pad);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Link.current == null || pad == null) { finish(); return; }
        Link.current.setListener(this);
        Link.current.resume();
    }

    @Override protected void onPause() {
        super.onPause();
        if (pad != null) pad.releaseAll();
        if (vibrator != null) vibrator.cancel();
        if (Link.current != null) Link.current.setListener(null);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) Link.replace(null);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /** Edge swipes happen by accident in games, so leaving takes two. */
    @Override public void onBackPressed() {
        if (pad != null && pad.keyboardOpen()) { pad.toggleKeyboard(); return; }
        long now = SystemClock.elapsedRealtime();
        if (now - lastBack < 2500) { finish(); return; }
        lastBack = now;
        Toast.makeText(this, "Go back again to disconnect", Toast.LENGTH_SHORT).show();
    }

    @Override public void onStatus(Link.Status status, String text) { pad.setStatus(status, text); }

    @Override public void onRumble(int strength) {
        if (!rumble || vibrator == null) return;
        if (strength <= 0) vibrator.cancel();
        else vibrator.vibrate(VibrationEffect.createOneShot(1500, Math.min(255, Math.max(1, strength))));
    }
}

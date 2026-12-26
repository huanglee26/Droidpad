package io.github.padlink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/** Full-screen controller. */
public class PadActivity extends Activity implements Link.Listener, SensorEventListener {
    private PadView pad;
    private Link link;   // the one this screen was opened for
    private Vibrator vibrator;
    private boolean rumble;
    private long lastBack;
    private SensorManager sensors;
    private boolean tiltSteering;
    private float steer;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        link = Link.current;
        if (link == null) { finish(); return; }
        SharedPreferences prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        rumble = prefs.getBoolean("haptics", true);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        int game = prefs.getInt("game", PadLayout.STANDARD);
        tiltSteering = game == PadLayout.RACING && prefs.getBoolean("tilt", false);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        pad = new PadView(this, prefs.getInt("layout", PadLayout.XBOX), game,
                prefs.getBoolean("analog", false), rumble, prefs.getBoolean("mouse", true),
                prefs.getBoolean("gestures", true),
                s -> { if (Link.current != null) Link.current.update(s); });
        setContentView(pad);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Link.current == null || pad == null) { finish(); return; }
        Link.current.setListener(this);
        Link.current.resume();
        if (tiltSteering && sensors != null) {
            Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    /** Holds the phone like a steering wheel: 40 degrees either way is full lock. */
    @Override public void onSensorChanged(SensorEvent e) {
        boolean flipped = getWindowManager().getDefaultDisplay().getRotation() == Surface.ROTATION_270;
        float x = flipped ? e.values[1] : -e.values[1], y = flipped ? -e.values[0] : e.values[0];
        steer += (Tilt.steer(x, y, e.values[2]) - steer) * 0.35f;   // smooths out hand shake
        pad.setTilt(steer);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override protected void onPause() {
        super.onPause();
        if (sensors != null) sensors.unregisterListener(this);
        steer = 0;
        if (pad != null) pad.setTilt(0);
        if (pad != null) pad.releaseAll();
        if (vibrator != null) vibrator.cancel();
        if (link == null) return;
        link.setListener(null);
        if (isFinishing()) close();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) close();
    }

    /** Android can destroy this screen late, so never close a newer connection. */
    private void close() { if (link != null && Link.current == link) Link.replace(null); }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /** Edge swipes happen by accident in games, so leaving takes two. */
    @Override public void onBackPressed() {
        if (pad != null && !pad.controllerShown()) { pad.show(PadLayout.TO_PAD); return; }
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

package io.github.padlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.WindowManager;

/** Feeds tilt steering and gyro aiming from the phone's sensors into a PadView. */
final class Motion implements SensorEventListener {
    private final SensorManager sensors;
    private final WindowManager windows;
    private final PadView pad;
    private final boolean canTilt;
    private boolean tilt;
    private final Gyro gyro;
    private float steer;
    private long last;

    /** toPc: the mouse only exists there, so other modes aim with the right stick. */
    Motion(Context c, PadView pad, boolean toPc) {
        sensors = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        windows = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        this.pad = pad;
        SharedPreferences p = c.getSharedPreferences("padlink", Context.MODE_PRIVATE);
        canTilt = p.getBoolean("tilt", false);
        tilt = canTilt && p.getInt("game", 0) == PadLayout.RACING;
        int mode = p.getInt("gyro", Gyro.OFF);
        if (mode == Gyro.MOUSE && !(toPc && p.getBoolean("mouse", true))) mode = Gyro.STICK;
        gyro = new Gyro(mode, p.getInt("gyroSpeed", 1));
        pad.setAimOnly(p.getBoolean("aimOnly", false));
    }

    static boolean hasGyro(Context c) {
        SensorManager s = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        return s != null && s.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null;
    }

    void start() {
        if (sensors == null) return;
        if (tilt || gyro.mode != Gyro.OFF) listen(Sensor.TYPE_ACCELEROMETER, 20_000);
        if (gyro.mode != Gyro.OFF) listen(Sensor.TYPE_GYROSCOPE, 8_000);
    }

    /** The user switched game type while playing. */
    void setGame(int game) {
        stop();
        tilt = canTilt && game == PadLayout.RACING;
        start();
    }

    private void listen(int type, int micros) {
        Sensor s = sensors.getDefaultSensor(type);
        if (s != null) sensors.registerListener(this, s, micros);
    }

    void stop() {
        if (sensors != null) sensors.unregisterListener(this);
        steer = 0; last = 0;
        pad.setTilt(0);
        pad.setAim(0, 0);
    }

    /** Device directions to screen directions, for each way the screen can be turned. */
    static float[] toScreen(int rotation, float x, float y, float z) {
        switch (rotation) {
            case 1: return new float[]{-y, x, z};
            case 2: return new float[]{-x, -y, z};
            case 3: return new float[]{y, -x, z};
            default: return new float[]{x, y, z};
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float[] v = toScreen(windows.getDefaultDisplay().getRotation(), e.values[0], e.values[1], e.values[2]);
        if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            gyro.gravity(v[0], v[1], v[2]);
            if (!tilt) return;
            steer += (Tilt.steer(v[0], v[1], v[2]) - steer) * 0.35f;   // smooths out hand shake
            pad.setTilt(steer);
            return;
        }
        float seconds = last == 0 ? 0 : (e.timestamp - last) / 1e9f;
        last = e.timestamp;
        gyro.rotate(v[0], v[1], v[2], seconds);
        if (gyro.mode == Gyro.MOUSE) pad.moveMouse(gyro.x, -gyro.y);
        else pad.setAim(gyro.x, gyro.y);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}

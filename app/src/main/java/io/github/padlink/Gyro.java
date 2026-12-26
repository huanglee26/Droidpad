package io.github.padlink;

/** Turns phone rotation into aiming, for the right stick or the mouse. No Android classes. */
final class Gyro {
    static final int OFF = 0, STICK = 1, MOUSE = 2;
    private static final float STILL = 0.035f;                 // radians per second; ignores sensor noise
    private static final float[] FULL = {5.5f, 3.5f, 2.2f};    // turning speed that means full stick
    private static final float[] COUNTS = {550, 950, 1600};    // mouse steps per radian

    final int mode, speed;
    float x, y;            // stick: -1..1. mouse: steps to move. Right and up are positive.
    private float upX, upY = 1, upZ;
    private boolean levelled;

    Gyro(int mode, int speed) { this.mode = mode; this.speed = Math.max(0, Math.min(2, speed)); }

    /** Gravity along the screen's right, up and out-of-screen directions. */
    void gravity(float gx, float gy, float gz) {
        float size = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (size < 1) return;
        float k = levelled ? 0.1f : 1;
        levelled = true;
        upX += (gx / size - upX) * k; upY += (gy / size - upY) * k; upZ += (gz / size - upZ) * k;
    }

    /** Rotation in radians per second around the same three directions. */
    void rotate(float wx, float wy, float wz, float seconds) {
        // Turning around the real vertical aims sideways however the phone is held.
        float side = -(wx * upX + wy * upY + wz * upZ), lift = wx;
        float rate = (float) Math.hypot(side, lift);
        x = y = 0;
        if (rate < STILL) return;
        if (mode == MOUSE) {
            float steps = COUNTS[speed] * Math.min(0.05f, seconds);
            x = side * steps; y = lift * steps;
        } else {
            // Start past the dead zone most games have, or slow movements would do nothing.
            float push = 0.16f + 0.84f * Math.min(1, (rate - STILL) / FULL[speed]);
            x = side / rate * push; y = lift / rate * push;
        }
    }
}

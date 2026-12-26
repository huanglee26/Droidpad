package io.github.padlink;

/** Turns gravity, measured along the screen's own axes, into steering. */
final class Tilt {
    private static final float DEAD = 2, FULL = 40;   // degrees

    static float steer(float right, float up, float out) {
        double turn = Math.toDegrees(Math.atan2(-right, Math.hypot(up, out)));
        double past = Math.max(0, Math.abs(turn) - DEAD) / (FULL - DEAD);
        return (float) (Math.signum(turn) * Math.min(1, past));
    }
}

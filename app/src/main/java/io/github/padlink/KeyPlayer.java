package io.github.padlink;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Sits between the controller and the link: passes input on as it is, or as keyboard and mouse. */
final class KeyPlayer {
    interface Out { void send(PadState s); }

    private static final int TICK = 8, NOTCH = 120, NOTCH_EVERY = 130;   // ms, wheel units, ms

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Out link;
    private final PadState in = new PadState(), out = new PadState(), sent = new PadState();
    private final Runnable tick = this::step;
    private KeyBinds binds;
    // Added to the running totals for good, so nothing jumps when switching back.
    private int moreX, moreY, moreWheel;
    private float restX, restY;
    private boolean moving;
    private long last, nextNotch;
    private int turning;

    KeyPlayer(Out link) { this.link = link; }

    /** null sends plain controller input. */
    void setBinds(KeyBinds b) {
        binds = b;
        step();
    }

    void update(PadState s) {
        in.set(s);
        step();
    }

    private void step() {
        clock.removeCallbacks(tick);
        long now = SystemClock.elapsedRealtime();
        int wheel = 0;
        boolean aiming = false;
        if (binds == null) out.set(in);
        else {
            wheel = Integer.signum(binds.apply(in, out));
            float[] speed = binds.mouse(in);
            aiming = speed[0] != 0 || speed[1] != 0;
            if (aiming) {
                // A stalled phone shouldn't throw the aim across the screen.
                float seconds = moving ? Math.min(50, now - last) / 1000f : 0;
                restX += speed[0] * seconds; restY += speed[1] * seconds;
                int x = (int) restX, y = (int) restY;
                restX -= x; restY -= y; moreX += x; moreY += y;
            } else restX = restY = 0;
        }
        if (wheel != 0 && (wheel != turning || now >= nextNotch)) {
            moreWheel += wheel * NOTCH;
            nextNotch = now + NOTCH_EVERY;
        }
        turning = wheel;
        moving = aiming;
        last = now;
        out.mx += moreX; out.my += moreY; out.wheel += moreWheel;
        if (!out.same(sent)) {
            sent.set(out);
            link.send(out);
        }
        if (aiming || wheel != 0) clock.postDelayed(tick, TICK);
    }
}

package io.github.padlink;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Turns the controller into fingers on the screen: which ones are down, and where. */
final class TapPlayer {
    /** Gets every finger that is down, as id, x and y in pixels. */
    interface Out { void fingers(int[] all); }

    private static final int TICK = 8, REST = 80, MOST = 10;   // ms, ms, fingers
    private static final float DEAD = 0.15f, TRAVEL = 0.22f;   // stick, and share of the screen height

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::step;
    private final Out out;
    private final PadState in = new PadState();
    private TapMap map = new TapMap();
    private int width, height;
    private int[] sent = {};
    private boolean moving, aiming, lifted;
    private float aimX, aimY;
    private long last, restSince;

    TapPlayer(Out out) { this.out = out; }

    void setMap(TapMap m) {
        release();
        map = m;
    }

    void setScreen(int w, int h) {
        if (w == width && h == height) return;
        release();
        width = w; height = h;
    }

    void update(PadState s) {
        in.set(s);
        step();
    }

    /** Lifts every finger. */
    void release() {
        in.clear();
        moving = aiming = lifted = false;
        clock.removeCallbacks(tick);
        send(new int[0]);
    }

    private void step() {
        clock.removeCallbacks(tick);
        if (width == 0) return;
        long now = SystemClock.elapsedRealtime();
        float seconds = Math.min(50, now - last) / 1000f;
        last = now;
        int held = in.buttons | (in.lt > 60 ? PadState.L2 : 0) | (in.rt > 60 ? PadState.R2 : 0);
        boolean again = false;
        List<int[]> down = new ArrayList<>();
        for (TapMap.Spot s : map.spots) {
            float x = (float) s.x / TapMap.WHOLE * width, y = (float) s.y / TapMap.WHOLE * height;
            int least = Math.min(width, height);
            if (s.input == TapMap.MOVE) {
                float[] to = stick(in.lx, in.ly);
                if (to == null) { moving = false; continue; }
                // Games need to see the finger land before it slides.
                if (moving) { x += to[0] * least * s.size * 0.012f; y -= to[1] * least * s.size * 0.012f; }
                else { moving = true; again = true; }
                add(down, s.input, x, y);
            } else if (s.input == TapMap.AIM) {
                again |= aim(s, x, y, least, seconds, now);
                if (aiming) add(down, s.input, aimX, aimY);
            } else if ((held >> s.input & 1) != 0) add(down, s.input, x, y);
        }
        int[] all = new int[Math.min(MOST, down.size()) * 3];
        for (int i = 0; i < all.length; i++) all[i] = down.get(i / 3)[i % 3];
        send(all);
        if (again) clock.postDelayed(tick, TICK);
    }

    /** Swipes like a thumb: slides, and when it runs out of room, lifts and starts again. Returns whether it needs more time. */
    private boolean aim(TapMap.Spot s, float x, float y, int least, float seconds, long now) {
        float[] to = stick(in.rx, in.ry);
        if (to == null) {
            lifted = false;
            if (!aiming) return false;
            // A short wait, so small corrections don't turn into many separate touches.
            if (restSince == 0) restSince = now;
            aiming = now - restSince < REST;
            if (!aiming) restSince = 0;
            return aiming;
        }
        restSince = 0;
        if (lifted) { lifted = false; return true; }
        if (!aiming) { aiming = true; aimX = x; aimY = y; return true; }
        float far = (float) Math.hypot(to[0], to[1]), speed = (float) Math.pow(far, 0.7) * least * s.size * 0.25f * seconds;
        aimX += to[0] * speed; aimY -= to[1] * speed;
        if (Math.hypot(aimX - x, aimY - y) > TRAVEL * least || aimX < 2 || aimY < 2 || aimX > width - 3 || aimY > height - 3) {
            aiming = false; lifted = true;
        }
        return true;
    }

    /** Right and up from -1 to 1, or null at rest. */
    private static float[] stick(int x, int y) {
        float fx = x / 32767f, fy = y / 32767f, far = (float) Math.hypot(fx, fy);
        if (far <= DEAD) return null;
        float k = Math.min(1, (far - DEAD) / (0.95f - DEAD)) / far;
        return new float[]{fx * k, fy * k};
    }

    private void add(List<int[]> down, int id, float x, float y) {
        down.add(new int[]{id, Math.round(Math.max(1, Math.min(width - 2, x))), Math.round(Math.max(1, Math.min(height - 2, y)))});
    }

    private void send(int[] all) {
        if (Arrays.equals(all, sent)) return;
        sent = all;
        out.fingers(all);
    }
}

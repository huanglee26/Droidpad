package io.github.padlink;

/** Logic of the controller setup screen: one press, then one release, per step. No Android classes. */
final class Learner {
    ControllerMap map = new ControllerMap();
    int step;
    private float[] rest, now;
    private ControllerMap.Source pending;
    private int heldKey = -1;

    boolean done() { return step >= ControllerMap.STEPS; }

    void restart() { map = new ControllerMap(); step = 0; pending = null; heldKey = -1; }

    void skip() { pending = null; heldKey = -1; step++; }

    /** Returns true when the step is finished. */
    boolean key(int code, boolean down) {
        if (done()) return false;
        boolean stick = step == ControllerMap.RIGHT_X || step == ControllerMap.RIGHT_Y;
        if (down) {
            if (pending == null && !stick && !taken(code)) { pending = new ControllerMap.Source(code); heldKey = code; }
            return false;
        }
        if (code != heldKey) return false;
        heldKey = -1;
        return pending != null && (pending.axis < 0 || settled()) && next();
    }

    boolean motion(float[] axes) {
        if (rest == null) rest = axes.clone();
        now = axes.clone();
        if (done()) return false;
        boolean trigger = step == ControllerMap.LT || step == ControllerMap.RT;
        boolean stick = step == ControllerMap.RIGHT_X || step == ControllerMap.RIGHT_Y;
        // Many triggers send a key as well; the axis is better because it is analog.
        if (pending == null || trigger && pending.axis < 0) {
            int best = -1;
            float most = 0.6f;
            for (int a = 0; a < axes.length; a++) {
                if (a == ControllerMap.X || a == ControllerMap.Y || a == ControllerMap.HAT_X || a == ControllerMap.HAT_Y) continue;
                float moved = Math.abs(axes[a] - rest[a]);
                if (moved > most && !axisTaken(a)) { most = moved; best = a; }
            }
            if (best >= 0) pending = new ControllerMap.Source(best, stick ? 0 : rest[best] < -0.5f ? -1
                    : rest[best] > 0.5f ? 1 : 0, axes[best] > rest[best] ? 1 : -1);
            return false;
        }
        return pending.axis >= 0 && heldKey < 0 && settled() && next();
    }

    private boolean settled() { return now == null || Math.abs(now[pending.axis] - rest[pending.axis]) < 0.25f; }

    private boolean next() { map.learned[step++] = pending; map.custom = true; pending = null; return true; }

    private boolean taken(int key) {
        for (ControllerMap.Source s : map.learned) if (s != null && s.key == key) return true;
        return false;
    }

    private boolean axisTaken(int axis) {
        for (ControllerMap.Source s : map.learned) if (s != null && s.axis == axis) return true;
        return false;
    }
}

package io.github.padlink;

import java.util.Set;

/** Turns raw buttons and axes of a real controller into a PadState. Plain maths, no Android classes. */
final class ControllerMap {
    // Android axis numbers
    static final int X = 0, Y = 1, Z = 11, RX = 12, RY = 13, RZ = 14, HAT_X = 15, HAT_Y = 16;
    static final int LTRIGGER = 17, RTRIGGER = 18, GAS = 22, BRAKE = 23, AXES = 48;

    /** What the setup screen asks for, in order. */
    static final int LT = 6, RT = 7, RIGHT_X = 13, RIGHT_Y = 14, STEPS = 15;
    private static final int[] BUTTON = {PadState.SOUTH, PadState.EAST, PadState.WEST, PadState.NORTH,
            PadState.L1, PadState.R1, 0, 0, PadState.SELECT, PadState.START, PadState.HOME, PadState.L3, PadState.R3};

    /** Android key codes for controllers it recognises: A B - X Y - L1 R1 L2 R2 L3 R3 Start Select Mode. */
    private static final int[] KNOWN = {PadState.SOUTH, PadState.EAST, 0, PadState.WEST, PadState.NORTH, 0,
            PadState.L1, PadState.R1, PadState.L2, PadState.R2, PadState.L3, PadState.R3,
            PadState.START, PadState.SELECT, PadState.HOME};
    /** Usual order of the plain numbered buttons 1-13 on controllers it doesn't. */
    private static final int[] NUMBERED = {PadState.WEST, PadState.SOUTH, PadState.EAST, PadState.NORTH,
            PadState.L1, PadState.R1, PadState.L2, PadState.R2, PadState.SELECT, PadState.START,
            PadState.L3, PadState.R3, PadState.HOME};

    /** One learned control: a key, or an axis with its resting value and direction. */
    static final class Source {
        final int key, axis, rest, dir;
        Source(int key) { this.key = key; axis = -1; rest = dir = 0; }
        Source(int axis, int rest, int dir) { key = -1; this.axis = axis; this.rest = rest; this.dir = dir; }

        /** 0 at rest, 1 when fully pressed. */
        float value(Set<Integer> keys, float[] axes) {
            if (axis < 0) return keys.contains(key) ? 1 : 0;
            return Math.max(0, Math.min(1, (axes[axis] - rest) / (dir - rest)));
        }

        @Override public String toString() { return axis < 0 ? "k" + key : "a" + axis + ":" + rest + ":" + dir; }
    }

    final Source[] learned = new Source[STEPS];
    boolean custom;

    static ControllerMap parse(String text) {
        ControllerMap m = new ControllerMap();
        if (text == null || text.isEmpty()) return m;
        try {
            for (String part : text.split(";")) {
                String[] p = part.split("=");
                int step = Integer.parseInt(p[0]);
                String[] v = p[1].substring(1).split(":");
                Source s = p[1].charAt(0) == 'k' ? new Source(Integer.parseInt(v[0]))
                        : new Source(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]));
                if (s.axis >= AXES || s.axis >= 0 && s.dir == s.rest) throw new IllegalArgumentException();
                m.learned[step] = s;
                m.custom = true;
            }
        } catch (RuntimeException damaged) { return new ControllerMap(); }
        return m;
    }

    String format() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < STEPS; i++) if (learned[i] != null)
            b.append(b.length() == 0 ? "" : ";").append(i).append('=').append(learned[i]);
        return b.toString();
    }

    /**
     * A setup learned through Android, for use on raw Linux input. For controllers it knows, Android
     * renames the trigger and right stick axes, so names that don't exist here get their raw equivalent.
     */
    ControllerMap forRaw(boolean[] has) {
        ControllerMap m = new ControllerMap();
        m.custom = custom;
        boolean old = has[RX] && has[RY] && !has[GAS] && !has[BRAKE];
        for (int i = 0; i < STEPS; i++) {
            Source s = learned[i];
            if (s != null && s.axis >= 0) {
                boolean left = s.axis == LTRIGGER || s.axis == BRAKE, right = s.axis == RTRIGGER || s.axis == GAS;
                if (left || right) {
                    int named = left ? BRAKE : GAS;
                    if (has[named]) s = new Source(named, 0, 1);
                    else if (old) s = new Source(left ? Z : RZ, -1, 1);
                } else if (old && i == RIGHT_X && s.axis == Z) s = new Source(RX, 0, s.dir);
                else if (old && i == RIGHT_Y && s.axis == RZ) s = new Source(RY, 0, s.dir);
            }
            m.learned[i] = s;
        }
        return m;
    }

    /** has[] tells which axes the controller really has; low[] is each axis's smallest value. */
    void read(Set<Integer> keys, float[] axes, boolean[] has, float[] low, PadState out) {
        out.clear();
        float lt, rt, rx, ry;
        if (custom) {
            for (int i = 0; i < BUTTON.length; i++)
                if (learned[i] != null && learned[i].value(keys, axes) > 0.5f) out.buttons |= BUTTON[i];
            lt = learned[LT] == null ? 0 : learned[LT].value(keys, axes);
            rt = learned[RT] == null ? 0 : learned[RT].value(keys, axes);
            rx = stick(learned[RIGHT_X], axes);
            ry = stick(learned[RIGHT_Y], axes);
        } else {
            for (int key : keys) {
                if (key >= 96 && key <= 110) out.buttons |= KNOWN[key - 96];
                else if (key >= 188 && key <= 200) out.buttons |= NUMBERED[key - 188];
                else if (key == 4) out.buttons |= PadState.SELECT;    // some send Back and Menu instead
                else if (key == 82) out.buttons |= PadState.START;
            }
            boolean named = has[LTRIGGER] || has[RTRIGGER] || has[GAS] || has[BRAKE];
            // Without named triggers, a pad with RX and RY has its right stick there and triggers on Z and RZ.
            boolean old = !named && has[RX] && has[RY];
            lt = named ? Math.max(pull(LTRIGGER, axes, has, low), pull(BRAKE, axes, has, low))
                    : old ? pull(Z, axes, has, low) : 0;
            rt = named ? Math.max(pull(RTRIGGER, axes, has, low), pull(GAS, axes, has, low))
                    : old ? pull(RZ, axes, has, low) : 0;
            // Simple pads only have on/off triggers.
            boolean analog = named || old && has[Z] && has[RZ];
            if (!analog && (out.buttons & PadState.L2) != 0) lt = 1;
            if (!analog && (out.buttons & PadState.R2) != 0) rt = 1;
            out.buttons &= ~(PadState.L2 | PadState.R2);
            rx = axes[old ? RX : Z];
            ry = axes[old ? RY : RZ];
        }
        if (axes[HAT_X] < -0.5f || keys.contains(21)) out.buttons |= PadState.LEFT;
        if (axes[HAT_X] > 0.5f || keys.contains(22)) out.buttons |= PadState.RIGHT;
        if (axes[HAT_Y] < -0.5f || keys.contains(19)) out.buttons |= PadState.UP;
        if (axes[HAT_Y] > 0.5f || keys.contains(20)) out.buttons |= PadState.DOWN;
        out.lt = Math.round(lt * 255);
        out.rt = Math.round(rt * 255);
        if (out.lt > 60) out.buttons |= PadState.L2;
        if (out.rt > 60) out.buttons |= PadState.R2;
        if (Math.hypot(axes[X], axes[Y]) > 0.06) { out.lx = full(axes[X]); out.ly = full(-axes[Y]); }
        if (Math.hypot(rx, ry) > 0.06) { out.rx = full(rx); out.ry = full(-ry); }
    }

    private static float stick(Source s, float[] axes) { return s == null || s.axis < 0 ? 0 : axes[s.axis] * s.dir; }

    private static float pull(int axis, float[] axes, boolean[] has, float[] low) {
        if (!has[axis]) return 0;
        float rest = low[axis] < -0.5f ? -1 : 0;   // some triggers rest at -1
        return Math.max(0, Math.min(1, (axes[axis] - rest) / (1 - rest)));
    }

    private static int full(float v) { return Math.round(Math.max(-1, Math.min(1, v)) * 32767); }
}

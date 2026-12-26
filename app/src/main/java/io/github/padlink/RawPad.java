package io.github.padlink;

import java.util.HashSet;
import java.util.Set;

/** A real controller read straight from Linux, translated to Android's numbers. No Android classes. */
final class RawPad {
    private static final int[] AXIS = new int[64];
    static {
        java.util.Arrays.fill(AXIS, -1);
        int[][] same = {{0, ControllerMap.X}, {1, ControllerMap.Y}, {2, ControllerMap.Z}, {3, ControllerMap.RX},
                {4, ControllerMap.RY}, {5, ControllerMap.RZ}, {6, 19}, {7, 20}, {8, 21},
                {9, ControllerMap.GAS}, {10, ControllerMap.BRAKE}, {16, ControllerMap.HAT_X}, {17, ControllerMap.HAT_Y}};
        for (int[] p : same) AXIS[p[0]] = p[1];
    }

    private final Set<Integer> keys = new HashSet<>();
    private final float[] axes = new float[ControllerMap.AXES], low = new float[ControllerMap.AXES];
    private final boolean[] has = new boolean[ControllerMap.AXES];
    private final int[] info;
    private final ControllerMap map;

    RawPad(int[] info, String savedMap) {
        this.info = info;
        for (int a = 0; a < 64; a++) {
            int to = AXIS[a];
            if (to < 0 || info[2 + a * 4] == 0) continue;
            has[to] = true;
            low[to] = centred(to) ? -1 : 0;
            axes[to] = scale(a, info[2 + a * 4 + 3]);
        }
        map = ControllerMap.parse(savedMap).forRaw(has);
    }

    static String prefKey(int[] info, String name) { return "map:" + info[0] + ":" + info[1] + ":" + name; }

    private static boolean centred(int axis) { return axis != ControllerMap.GAS && axis != ControllerMap.BRAKE && axis != 19; }

    private float scale(int a, int value) {
        float min = info[2 + a * 4 + 1], max = info[2 + a * 4 + 2];
        if (max <= min) return 0;
        float part = (value - min) / (max - min);
        return centred(AXIS[a]) ? part * 2 - 1 : part;
    }

    void events(int[] e) {
        for (int i = 0; i + 2 < e.length; i += 3) {
            int code = e[i + 1], value = e[i + 2];
            if (e[i] == 1) {
                int key = key(code);
                if (key == 0) continue;
                if (value != 0) keys.add(key); else keys.remove(key);
            } else if (e[i] == 3 && code < 64 && AXIS[code] >= 0) axes[AXIS[code]] = scale(code, value);
        }
    }

    void read(PadState out) { map.read(keys, axes, has, low, out); }

    /** The same table as Android's own Generic.kl. */
    static int key(int linux) {
        if (linux >= 0x130 && linux <= 0x139) return 96 + linux - 0x130;     // A B C X Y Z L1 R1 L2 R2
        if (linux >= 0x120 && linux <= 0x12f) return 188 + linux - 0x120;    // numbered buttons
        switch (linux) {
            case 0x13a: return 109;             // select
            case 0x13b: return 108;             // start
            case 0x13c: case 172: return 110;   // home
            case 0x13d: return 106;             // stick clicks
            case 0x13e: return 107;
            case 158: return 4;                 // back
            case 139: return 82;                // menu
            case 0x220: return 19;              // D-pad as buttons
            case 0x221: return 20;
            case 0x222: return 21;
            case 0x223: return 22;
            default: return 0;
        }
    }
}

package io.github.padlink;

/** Standard HID gamepad: 16 buttons, hat switch, two sticks and two analog triggers. */
final class HidReport {
    static final int ID = 1, MOUSE_ID = 2, KEYS_ID = 3, MOUSE_SIZE = 5;

    static final byte[] DESCRIPTOR = bytes(
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, ID,          // Gamepad, report 1
            0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x10, 0x81, 0x02,                    // buttons 1-16
            0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3B, 0x01,
            0x65, 0x14, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42,        // hat, with a neutral state
            0x65, 0x00, 0x45, 0x00, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,   // padding
            0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,        // X, Y, Z, Rz
            0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
            0x05, 0x02, 0x09, 0xC5, 0x09, 0xC4,                    // brake = left, gas = right
            0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
            0xC0);

    /** Three-button mouse with two-way scrolling, and a keyboard; added after the gamepad when that option is on. */
    private static final byte[] MOUSE = bytes(
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE_ID, 0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x03, 0x81, 0x02, 0x75, 0x05, 0x95, 0x01, 0x81, 0x03,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F,
            0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
            0x05, 0x0C, 0x0A, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06, 0xC0, 0xC0,   // sideways scroll
            // Keyboard: modifiers, a spare byte, then six keys
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYS_ID,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x75, 0x08, 0x95, 0x01, 0x81, 0x03,
            0x19, 0x00, 0x29, 0x65, 0x15, 0x00, 0x25, 0x65,
            0x75, 0x08, 0x95, 0x06, 0x81, 0x00, 0xC0);

    static byte[] keys(PadState s) {
        byte[] r = new byte[8];
        r[0] = (byte) s.mods;
        for (int i = 0; i < 6; i++) r[2 + i] = (byte) (s.keys >> (8 * i));
        return r;
    }

    static byte[] descriptor(boolean mouse) {
        if (!mouse) return DESCRIPTOR;
        byte[] all = java.util.Arrays.copyOf(DESCRIPTOR, DESCRIPTOR.length + MOUSE.length);
        System.arraycopy(MOUSE, 0, all, DESCRIPTOR.length, MOUSE.length);
        return all;
    }

    /** Next mouse report, moving "sent" towards "now"; null when there is nothing left to send. */
    static byte[] mouse(PadState now, PadState sent) {
        int dx = step(now.mx - sent.mx), dy = step(now.my - sent.my), w = step((now.wheel - sent.wheel) / 120);
        int p = step((now.pan - sent.pan) / 120);
        if (dx == 0 && dy == 0 && w == 0 && p == 0 && now.mouse == sent.mouse) return null;
        sent.mx += dx; sent.my += dy; sent.wheel += w * 120; sent.pan += p * 120; sent.mouse = now.mouse;
        return bytes(now.mouse, dx, dy, w, p);
    }

    private static int step(int v) { return Math.max(-127, Math.min(127, v)); }

    /** Button order Linux and Android expect from a HID gamepad (slots 3 and 6 stay unused). */
    private static final int[] ORDER = {
            PadState.SOUTH, PadState.EAST, 0, PadState.WEST, PadState.NORTH, 0,
            PadState.L1, PadState.R1, PadState.L2, PadState.R2,
            PadState.SELECT, PadState.START, PadState.HOME, PadState.L3, PadState.R3, PadState.EXTRA};

    static byte[] pack(PadState s) {
        int b = 0;
        for (int i = 0; i < ORDER.length; i++) if ((s.buttons & ORDER[i]) != 0) b |= 1 << i;
        return bytes(b, b >> 8, hat(s.buttons),
                axis(s.lx), axis(-s.ly), axis(s.rx), axis(-s.ry), s.lt, s.rt);
    }

    static int hat(int b) {
        boolean u = (b & PadState.UP) != 0, d = (b & PadState.DOWN) != 0;
        boolean l = (b & PadState.LEFT) != 0, r = (b & PadState.RIGHT) != 0;
        if (u) return r ? 1 : l ? 7 : 0;
        if (d) return r ? 3 : l ? 5 : 4;
        return r ? 2 : l ? 6 : 8;
    }

    private static int axis(int v) { return Math.max(0, Math.min(255, 128 + Math.round(v * 127.5f / 32767f))); }

    static byte[] bytes(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }
}

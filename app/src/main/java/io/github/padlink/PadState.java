package io.github.padlink;

/** One snapshot of the controller. Buttons are named by position, so every layout shares them. */
final class PadState {
    static final int SOUTH = 1, EAST = 1 << 1, WEST = 1 << 2, NORTH = 1 << 3;
    static final int L1 = 1 << 4, R1 = 1 << 5, L2 = 1 << 6, R2 = 1 << 7;
    static final int SELECT = 1 << 8, START = 1 << 9, HOME = 1 << 10, L3 = 1 << 11, R3 = 1 << 12;
    static final int UP = 1 << 13, DOWN = 1 << 14, LEFT = 1 << 15, RIGHT = 1 << 16;
    /** Touchpad click on the PlayStation layout, capture on the Switch layout. */
    static final int EXTRA = 1 << 17;

    int buttons;
    int lt, rt;          // 0..255
    int lx, ly, rx, ry;  // -32767..32767, up and right are positive

    // Mouse. Movement is a running total, so a lost packet never loses distance.
    static final int LEFT_CLICK = 1, RIGHT_CLICK = 2, MIDDLE_CLICK = 4;
    int mx, my, wheel, pan;   // right, down, scroll-up and scroll-right are positive; 120 wheel units = one notch
    int mouse;           // held mouse buttons

    int mods;            // held Ctrl/Shift/Alt/Win, as in a USB keyboard report
    long keys;           // up to six held keys, one USB key code per byte

    void set(PadState o) {
        mods = o.mods; keys = o.keys;
        mx = o.mx; my = o.my; wheel = o.wheel; pan = o.pan; mouse = o.mouse;
        buttons = o.buttons; lt = o.lt; rt = o.rt;
        lx = o.lx; ly = o.ly; rx = o.rx; ry = o.ry;
    }

    /** Releases the controller. The mouse totals stay, because they only ever add up. */
    void clear() { mods = 0; keys = 0; buttons = lt = rt = lx = ly = rx = ry = 0; }

    boolean same(PadState o) {
        return sameController(o) && sameKeys(o) && mx == o.mx && my == o.my && wheel == o.wheel && pan == o.pan && mouse == o.mouse;
    }

    boolean sameKeys(PadState o) { return mods == o.mods && keys == o.keys; }

    void addKey(int code) {
        for (int i = 0; i < 48; i += 8) {
            long at = keys >> i & 255;
            if (at == code) return;
            if (at == 0) { keys |= (long) code << i; return; }
        }
    }

    boolean sameController(PadState o) {
        return buttons == o.buttons && lt == o.lt && rt == o.rt
                && lx == o.lx && ly == o.ly && rx == o.rx && ry == o.ry;
    }
}

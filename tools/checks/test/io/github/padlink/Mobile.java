package io.github.padlink;

/** Checks for the Mobile layout: floating sticks, aiming from the fire button, and swiping to aim. */
final class Mobile {
    private static final int W = 2400, H = 1080;

    private static PadLayout.Item item(PadLayout l, int kind, int mask) {
        for (PadLayout.Item i : l.items) if (i.kind == kind && i.mask == mask) return i;
        throw new AssertionError(kind + "." + mask);
    }

    /** Lets the swipe timer run. */
    private static void ticks(PadView v, int n) { for (int i = 0; i < n; i++) { T.adv(16); v.runQ(); } }

    static void run(int[][] sizes) throws Exception {
        PadState g = new PadState();
        for (int style = 0; style < 3; style++) for (int[] s : sizes) {
            PadView v = new PadView(null, style, PadLayout.MOBILE, false, false, true, true, g::set);
            v.onSizeChanged(s[0], s[1], 0, 0);
            PadLayout l = new PadLayout(style, PadLayout.MOBILE, s[0], s[1], true);
            String w = "mobile " + style + " " + s[0] + "x" + s[1];
            float u = l.unit, r = PadLayout.FLOAT_REACH * u;
            // the stick starts under the thumb, from many places on each side
            int left = 0, right = 0;
            for (float x = 3 * u; x < s[0]; x += 7 * u) for (float y = 22 * u; y < s[1]; y += 7 * u) {
                boolean free = true, inArea = false;
                for (PadLayout.Item i : l.items) if (i.area()) inArea |= i.hit(x, y, 0); else free &= !i.hit(x, y, 1.6f * u);
                if (!free || !inArea) continue;
                v.onTouchEvent(T.ev(0, 0, x, y));
                T.ok(g.sameController(new PadState()), w + " landing does nothing");
                v.onTouchEvent(T.ev(2, 0, x, y - r));
                boolean isLeft = x < s[0] / 2f;
                if (isLeft) left++; else right++;
                T.ok((isLeft ? g.ly : g.ry) > 32700 && (isLeft ? g.ry : g.ly) == 0 && g.lx == 0 && g.rx == 0, w + " up " + x + "," + y);
                v.onTouchEvent(T.ev(1, 0, x, y - r));
                T.ok(g.sameController(new PadState()), w + " let go");
            }
            T.ok(left > 25 && right > 25, w + " enough room " + left + "/" + right);
        }

        PadView v = new PadView(null, PadLayout.XBOX, PadLayout.MOBILE, true, false, true, true, g::set);
        v.onSizeChanged(W, H, 0, 0);
        PadLayout l = new PadLayout(PadLayout.XBOX, PadLayout.MOBILE, W, H, true);
        float u = l.unit, r = PadLayout.FLOAT_REACH * u;
        PadLayout.Item fire = item(l, PadLayout.TRIGGER_R, PadState.R2), a = item(l, PadLayout.FACE, PadState.SOUTH);
        float lx = 30 * u, ly = 60 * u, rx = W - 66 * u, ry = 65 * u;

        // half way is half power; far past the edge the stick follows, so turning back is instant
        v.onTouchEvent(T.ev(0, 0, lx, ly));
        v.onTouchEvent(T.ev(2, 0, lx + r / 2, ly));
        T.ok(g.lx > 12000 && g.lx < 18000, "half power " + g.lx);
        v.onTouchEvent(T.ev(2, 0, lx + 5 * r, ly));
        T.ok(g.lx > 32700, "stays full");
        v.onTouchEvent(T.ev(2, 0, lx + 3.5f * r, ly));
        T.ok(g.lx < -12000, "turns back at once " + g.lx);
        // both thumbs, then a third finger on a button; a second finger on the same side changes nothing
        v.onTouchEvent(T.ev(5, 1, lx + 3 * r, ly, rx, ry));
        v.onTouchEvent(T.ev(2, 1, lx + 3 * r, ly, rx, ry + r));
        T.ok(g.lx < -32700 && g.ry < -32700 && g.rx == 0, "both sticks");
        v.onTouchEvent(T.ev(5, 2, lx + 3 * r, ly, rx, ry + r, a.x, a.y));
        T.ok(g.buttons == PadState.SOUTH && g.lx < -32700 && g.ry < -32700, "and a button");
        v.setStatus(Link.Status.CONNECTED, "Wi-Fi  4 ms");
        T.shot(v, new int[]{W, H}, "mobile_playing");
        v.onTouchEvent(T.ev(5, 3, lx + 3 * r, ly, rx, ry + r, a.x, a.y, 30 * u, 50 * u));
        T.ok(g.lx < -32700, "one thumb per stick");
        v.onTouchEvent(T.ev(3, 0, 0, 0));
        T.ok(g.sameController(new PadState()), "cancel");

        // fire: full power although analog triggers are on, ignores wobble, then aims while still firing
        v.onTouchEvent(T.ev(0, 0, fire.x, fire.y));
        T.ok(g.rt == 255 && g.buttons == PadState.R2 && g.rx == 0, "fire");
        v.onTouchEvent(T.ev(2, 0, fire.x - 3 * u, fire.y + 2 * u));
        T.ok(g.rt == 255 && g.rx == 0 && g.ry == 0, "wobble");
        v.onTouchEvent(T.ev(2, 0, fire.x - 30 * u, fire.y));
        T.ok(g.rt == 255 && g.rx < -32700, "fire and aim");
        v.onTouchEvent(T.ev(1, 0, fire.x - 30 * u, fire.y));
        T.ok(g.sameController(new PadState()), "fire ends");

        // swiping, switched on from the menu
        PadLayout menu = new PadLayout(PadLayout.MENU, PadLayout.MOBILE, W, H, true);
        v.show(PadLayout.TO_MENU);
        PadLayout.Item way = item(menu, PadLayout.TOGGLE, PadLayout.TO_SWIPE);
        T.d(v, way); T.u(v, way);
        T.ok(v.controllerShown(), "menu closes");
        v.show(PadLayout.TO_MENU);
        T.shot(v, new int[]{W, H}, "menu_mobile");
        v.show(PadLayout.TO_PAD);
        v.onTouchEvent(T.ev(0, 0, rx, ry));
        int slow = 0, fast = 0;
        for (int i = 1; i <= 10; i++) { v.onTouchEvent(T.ev(2, 0, rx + i * u * 0.5f, ry)); ticks(v, 1); }
        slow = g.rx;
        for (int i = 1; i <= 10; i++) { v.onTouchEvent(T.ev(2, 0, rx + 5 * u + i * u * 3, ry)); ticks(v, 1); }
        fast = g.rx;
        T.ok(slow > 8000 && slow < 16000 && fast > 30000 && Math.abs(g.ry) < 50, "speed becomes push " + slow + " " + fast);
        ticks(v, 12);
        T.ok(g.rx == 0 && v.q.isEmpty(), "stops with the thumb " + g.rx);
        v.onTouchEvent(T.ev(2, 0, rx, ry - 10 * u)); ticks(v, 1);
        T.ok(g.ry > 8000, "up is up");
        v.releaseAll();
        T.ok(g.sameController(new PadState()) && v.q.isEmpty(), "released");

        // with keyboard keys the thumb moves a real mouse, also from the fire button
        KeyBinds b = KeyBinds.wasd();
        KeyPlayer player = new KeyPlayer(g::set);
        PadView k = new PadView(null, PadLayout.XBOX, PadLayout.MOBILE, false, false, true, true, player::update);
        k.onSizeChanged(W, H, 0, 0);
        k.show(PadLayout.TO_SWIPE);
        k.setBinds(b); player.setBinds(b);
        int mx = g.mx, my = g.my;
        k.onTouchEvent(T.ev(0, 0, rx, ry));
        for (int i = 1; i <= 10; i++) k.onTouchEvent(T.ev(2, 0, rx + i * u, ry - i * u));
        k.onTouchEvent(T.ev(1, 0, rx + 10 * u, ry - 10 * u));
        T.ok(Math.abs(g.mx - mx - 140) < 3 && Math.abs(g.my - my + 140) < 3 && g.keys == 0, "mouse follows " + (g.mx - mx));
        mx = g.mx;
        k.onTouchEvent(T.ev(0, 0, fire.x, fire.y));
        k.onTouchEvent(T.ev(2, 0, fire.x - 5 * u, fire.y));
        T.ok(g.mouse == 1 && g.mx < mx - 60, "shoot and aim");
        k.onTouchEvent(T.ev(1, 0, fire.x - 5 * u, fire.y));
        T.ok(g.mouse == 0, "stops shooting");
        k.onTouchEvent(T.ev(0, 0, lx, ly));
        k.onTouchEvent(T.ev(2, 0, lx, ly - r));
        T.ok(g.keys == 0x1A, "left side runs forward");
        k.onTouchEvent(T.ev(1, 0, lx, ly));
        T.shot(k, new int[]{W, H}, "mobile_keys");
    }
}

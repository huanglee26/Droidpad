package io.github.padlink;

import java.util.Random;

/** Checks for the No-look layout: large zones, stick clicks, long presses and thumb drift. */
final class NoLook {
    private static final int W = 2400, H = 1080;

    private static PadLayout.Item item(PadLayout l, int kind, int mask) {
        for (PadLayout.Item i : l.items) if (i.kind == kind && i.mask == mask) return i;
        throw new AssertionError(kind + "." + mask);
    }

    private static void tap(PadView v, float x, float y, int ms) {
        v.onTouchEvent(T.ev(0, 0, x, y)); T.adv(ms); v.onTouchEvent(T.ev(1, 0, x, y));
    }

    static void run(int[][] sizes) throws Exception {
        PadState g = new PadState(), rest = new PadState();
        for (int style = 0; style < 3; style++) for (int[] s : sizes) {
            PadView v = new PadView(null, style, PadLayout.NO_LOOK, true, false, true, true, g::set);
            v.onSizeChanged(s[0], s[1], 0, 0);
            PadLayout l = new PadLayout(style, PadLayout.NO_LOOK, s[0], s[1], true);
            String w = "nolook " + style + " " + s[0] + "x" + s[1];
            for (PadLayout.Item i : l.items) {
                if (i.mask == 0 || i.kind == PadLayout.TOGGLE || i.mask == PadState.HOME) continue;
                // anywhere on a button counts, and a trigger is always a full pull
                for (float a = -0.9f; a <= 0.9f; a += 0.9f) {
                    v.onTouchEvent(T.ev(0, 0, i.x + a * i.hw, i.y - a * i.hh));
                    T.ok(g.buttons == i.mask && (i.kind != PadLayout.TRIGGER_L || g.lt == 255), w + " press " + i.label);
                    v.onTouchEvent(T.ev(1, 0, i.x, i.y));
                }
            }
            for (int kind : new int[]{PadLayout.ZONE_FACE, PadLayout.ZONE_DPAD}) {
                PadLayout.Item z = item(l, kind, 0);
                int[] want = kind == PadLayout.ZONE_FACE ? PadLayout.FACES : PadLayout.ARROWS;
                T.ok(Math.min(z.hw, z.hh) >= 19 * l.unit, w + " large");
                for (int k = 0; k < 4; k++) {
                    v.onTouchEvent(T.ev(0, 0, z.x + (k == 1 ? .5f : k == 3 ? -.5f : 0) * z.hw, z.y + (k == 2 ? .5f : k == 0 ? -.5f : 0) * z.hh));
                    T.ok(g.buttons == want[k], w + " wedge " + kind + "." + k);
                    v.onTouchEvent(T.ev(1, 0, 0, 0));
                    T.ok(g.same(rest) || g.sameController(rest), w + " let go");
                }
            }
        }

        PadView v = new PadView(null, PadLayout.XBOX, PadLayout.NO_LOOK, false, false, true, true, g::set);
        v.onSizeChanged(W, H, 0, 0);
        PadLayout l = new PadLayout(PadLayout.XBOX, PadLayout.NO_LOOK, W, H, true);
        PadLayout.Item face = item(l, PadLayout.ZONE_FACE, 0);
        float u = l.unit, lx = 25 * u, ly = 65 * u;

        // sliding changes buttons, without flicker on the border
        v.onTouchEvent(T.ev(0, 0, face.x, face.y + face.hh * .5f));
        v.onTouchEvent(T.ev(2, 0, face.x + face.hw * .52f, face.y + face.hh * .5f));
        T.ok(g.buttons == PadState.SOUTH, "holds on near the border");
        v.onTouchEvent(T.ev(2, 0, face.x + face.hw * .8f, face.y + face.hh * .1f));
        T.ok(g.buttons == PadState.EAST, "slides to the next");
        v.onTouchEvent(T.ev(1, 0, 0, 0));

        // stick, and its click below: the same thumb presses it, then steers
        v.onTouchEvent(T.ev(0, 0, lx, ly)); v.onTouchEvent(T.ev(2, 0, lx, ly - 13 * u));
        T.ok(g.ly > 32700 && g.buttons == 0, "stick");
        v.onTouchEvent(T.ev(2, 0, lx, 95 * u));
        T.ok(g.ly < -32700 && g.buttons == 0, "pulling back over the click doesn't press it");
        v.onTouchEvent(T.ev(1, 0, lx, ly));
        PadLayout.Item l3 = item(l, PadLayout.BUTTON, PadState.L3), r3 = item(l, PadLayout.BUTTON, PadState.R3);
        v.onTouchEvent(T.ev(0, 0, l3.x, l3.y));
        v.onTouchEvent(T.ev(2, 0, l3.x + 2 * u, l3.y - 2 * u));
        T.ok(g.buttons == PadState.L3 && g.lx == 0 && g.ly == 0, "click without steering");
        v.onTouchEvent(T.ev(2, 0, l3.x, l3.y - 30 * u));
        T.ok(g.buttons == PadState.L3 && g.ly > 32700 && g.ry == 0, "sprint");
        v.onTouchEvent(T.ev(5, 1, l3.x, l3.y - 30 * u, r3.x, r3.y));
        v.onTouchEvent(T.ev(2, 1, l3.x, l3.y - 30 * u, r3.x + 20 * u, r3.y));
        T.ok(g.buttons == (PadState.L3 | PadState.R3) && g.ly > 32700 && g.rx > 32700, "both clicks");
        v.onTouchEvent(T.ev(3, 0, 0, 0));
        T.ok(g.sameController(rest), "sprint ends");

        // double-tapping the stick clicks it as well
        T.adv(5000);
        v.onTouchEvent(T.ev(0, 0, lx, ly)); v.onTouchEvent(T.ev(2, 0, lx, ly - 13 * u));
        T.adv(100); v.onTouchEvent(T.ev(1, 0, lx, ly - 13 * u)); T.adv(100);
        v.onTouchEvent(T.ev(0, 0, lx, ly));
        T.ok(g.buttons == 0, "a flick isn't a tap");
        v.onTouchEvent(T.ev(1, 0, lx, ly)); T.adv(5000);
        float[] xs = {lx, l.restX(item(l, PadLayout.AREA_R, 0))};
        for (int k = 0; k < 2; k++) {
            int click = k == 0 ? PadState.L3 : PadState.R3;
            tap(v, xs[k], ly, 60); T.adv(100);
            v.onTouchEvent(T.ev(0, 0, xs[k] + 5 * u, ly));
            T.ok(g.buttons == click, "double tap " + k);
            v.onTouchEvent(T.ev(2, 0, xs[k] + 5 * u, ly - 13 * u));
            T.ok(g.buttons == click && (k == 0 ? g.ly : g.ry) > 32700, "double tap and steer " + k);
            v.onTouchEvent(T.ev(1, 0, xs[k], ly));
            T.ok(g.sameController(rest), "double tap ends");
            T.adv(5000);
            tap(v, xs[k], ly, 60); T.adv(600); tap(v, xs[k], ly, 60);
            T.ok(g.buttons == 0, "slow taps do nothing");
            T.adv(5000);
        }

        // long presses only
        PadLayout.Item home = item(l, PadLayout.BUTTON, PadState.HOME), gear = item(l, PadLayout.TOGGLE, PadLayout.TO_MENU);
        tap(v, home.x, home.y, 100); v.runQ();
        T.ok(g.buttons == 0, "short Home ignored");
        v.onTouchEvent(T.ev(0, 0, home.x, home.y));
        T.ok(g.buttons == 0, "Home waits");
        v.runQ();
        T.ok(g.buttons == PadState.HOME, "Home held");
        v.onTouchEvent(T.ev(1, 0, home.x, home.y));
        T.ok(g.buttons == 0, "Home released");
        tap(v, gear.x, gear.y, 100); v.runQ();
        T.ok(v.controllerShown(), "short menu press ignored");
        v.onTouchEvent(T.ev(0, 0, gear.x, gear.y)); v.runQ();
        T.ok(!v.controllerShown(), "menu held");
        v.onTouchEvent(T.ev(1, 0, gear.x, gear.y));
        v.show(PadLayout.TO_PAD);

        // a thumb that always lands low and to the right: misses must become rarer, and other buttons stay reachable
        PadView d = new PadView(null, PadLayout.XBOX, PadLayout.NO_LOOK, false, false, true, true, g::set);
        d.onSizeChanged(W, H, 0, 0);
        Random r = new Random(3);
        int early = 0, late = 0;
        for (int n = 0; n < 800; n++) {
            int k = r.nextInt(4);
            float x = (k == 1 ? .5f : k == 3 ? -.5f : 0) + .22f + (float) r.nextGaussian() * .17f;
            float y = (k == 2 ? .5f : k == 0 ? -.5f : 0) + .2f + (float) r.nextGaussian() * .17f;
            d.onTouchEvent(T.ev(0, 0, face.x + x * face.hw, face.y + y * face.hh));
            boolean miss = g.buttons != PadLayout.FACES[k];
            d.onTouchEvent(T.ev(1, 0, 0, 0));
            if (miss) if (n < 15) early++; else if (n >= 400) late++;
        }
        System.out.println("no-look misses: first 15 " + early + ", last 400 " + late);
        T.ok(late < 60, "learns the thumb " + late);

        v.setStatus(Link.Status.CONNECTED, "Wi-Fi  4 ms");
        T.shot(v, new int[]{W, H}, "nolook_rest");
        v.onTouchEvent(T.ev(0, 0, lx, ly));
        v.onTouchEvent(T.ev(5, 1, lx, ly, face.x, face.y + face.hh * .5f));
        v.onTouchEvent(T.ev(2, 0, lx + 8 * u, ly - 8 * u, face.x, face.y + face.hh * .5f));
        T.ok(g.buttons == PadState.SOUTH && g.lx > 9000 && g.ly > 9000, "move and press");
        T.shot(v, new int[]{W, H}, "nolook_playing");
        v.releaseAll();
        v.setBinds(KeyBinds.wasd());
        T.shot(v, new int[]{W, H}, "nolook_keys");
        PadView p = new PadView(null, PadLayout.PLAYSTATION, PadLayout.NO_LOOK, false, false, true, true, g::set);
        p.onSizeChanged(1280, 720, 0, 0);
        T.shot(p, new int[]{1280, 720}, "nolook_ps");
    }
}

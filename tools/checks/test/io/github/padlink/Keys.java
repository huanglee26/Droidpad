package io.github.padlink;

import java.util.List;

/** Checks for controller buttons that act as keyboard keys and mouse. */
final class Keys {
    private static final int W = 2400, H = 1080;
    private static final PadState got = new PadState();
    private static int sends;

    private static void ticks(int n) {
        for (int i = 0; i < n; i++) { T.adv(8); android.os.Handler.run(); }
    }

    private static boolean controllerRests() { return got.sameController(new PadState()); }

    static void run() throws Exception {
        android.os.Handler.q.clear();
        KeyPlayer player = new KeyPlayer(s -> { got.set(s); sends++; });
        PadView v = new PadView(null, PadLayout.XBOX, PadLayout.STANDARD, false, false, true, true, player::update);
        v.onSizeChanged(W, H, 0, 0);
        PadLayout l = new PadLayout(PadLayout.XBOX, PadLayout.STANDARD, W, H, true);
        KeyBinds b = KeyBinds.wasd();
        player.setBinds(b);
        v.setBinds(b);

        // every touch control sends exactly its own key or click, and no controller input
        for (PadLayout.Item i : l.items) {
            int code = b.get(i.mask);
            if (i.kind == PadLayout.TOGGLE || i.kind == PadLayout.TOUCHPAD || i.mask == 0) continue;
            T.d(v, i);
            T.ok(controllerRests(), "no controller input " + i.label);
            T.ok(got.mods == (code >= 0xE0 && code < 0x100 ? 1 << (code - 0xE0) : 0) && got.keys == (code < 0xE0 ? code : 0)
                    && got.mouse == (code >= 0x100 ? code & 7 : 0), "bind " + i.label + " " + got.keys);
            T.u(v, i);
            T.ok(got.mods == 0 && got.keys == 0 && got.mouse == 0, "bind released " + i.label);
        }

        // a real controller: run diagonally, sprint, jump and shoot together
        PadState p = new PadState();
        p.lx = 23000; p.ly = 23000; p.buttons = PadState.L3 | PadState.SOUTH; p.rt = 255;
        v.setController(p);
        T.ok(has(0x1A) && has(0x07) && has(0x2C) && got.mods == 2 && got.mouse == 1, "all together");
        p.clear(); p.lx = 32767; p.ly = 3000;
        v.setController(p);
        T.ok(got.keys == 0x07 && got.mouse == 0, "straight right is only D");
        v.setController(new PadState());
        T.ok(got.keys == 0 && android.os.Handler.q.isEmpty(), "at rest, no timer");

        // the right stick keeps moving the mouse while it is held still, and stops at once
        int x = got.mx, y = got.my;
        p.clear(); p.rx = 32767;
        v.setController(p);
        ticks(125);
        T.ok(Math.abs(got.mx - x - 1200) < 15 && got.my == y, "a second of aim " + (got.mx - x));
        p.rx = 0; p.ry = 16384;
        v.setController(p);
        y = got.my;
        ticks(25);
        T.ok(got.my < y - 20 && got.my > y - 120, "half up is slow " + (got.my - y));
        v.setController(new PadState());
        x = got.mx; y = got.my;
        ticks(5);
        T.ok(got.mx == x && got.my == y && android.os.Handler.q.isEmpty(), "aim stops");
        p.clear(); p.rx = 3000;
        v.setController(p);
        ticks(20);
        T.ok(got.mx == x, "stick drift ignored");
        v.setController(new PadState());

        // wheel: one notch at once, more while held
        b.put(PadState.UP, KeyBinds.WHEEL_UP);
        p.clear(); p.buttons = PadState.UP;
        int w = got.wheel;
        v.setController(p);
        T.ok(got.wheel == w + 120, "wheel notch");
        ticks(35);
        T.ok(got.wheel == w + 360, "wheel repeats " + (got.wheel - w));
        v.setController(new PadState());

        // back to a controller while holding a button: nothing sticks and the mouse doesn't jump
        x = got.mx; w = got.wheel;
        p.clear(); p.buttons = PadState.SOUTH;
        v.setController(p);
        player.setBinds(null);
        T.ok(got.keys == 0 && got.buttons == PadState.SOUTH && got.mx == x && got.wheel == w, "switch back");
        player.setBinds(b);
        T.ok(got.keys == 0x2C && got.buttons == 0, "and forth");
        v.setController(new PadState());

        // the menu button turns it on and off
        int[] toggled = {0};
        v.setOnKeys(() -> toggled[0]++);
        PadLayout menu = new PadLayout(PadLayout.MENU, 0, W, H, true);
        v.show(PadLayout.TO_MENU);
        T.shot(v, new int[]{W, H}, "menu_keys");
        for (PadLayout.Item i : menu.items) if (i.kind == PadLayout.TOGGLE && i.mask == PadLayout.TO_KEYS) { T.d(v, i); T.u(v, i); }
        T.ok(toggled[0] == 1 && v.controllerShown(), "menu switch");
        T.shot(v, new int[]{W, H}, "keys_standard");
        for (int style = 0; style < 3; style++) for (int game = 2; game < 4; game++) {
            PadView o = new PadView(null, style, game, false, false, true, true, s -> { });
            o.setBinds(game == 3 ? KeyBinds.arrows() : KeyBinds.wasd());
            o.onSizeChanged(W, H, 0, 0);
            T.shot(o, new int[]{W, H}, "keys_" + style + "_" + game);
        }

        // saving
        KeyBinds odd = KeyBinds.arrows();
        odd.name = "My game | é\n2";
        List<KeyBinds> back = KeyBinds.parse(odd.format() + "\njunk|1\n" + b.format().replaceFirst("\\|0\\|", "|x|") + "\n");
        T.ok(back.size() == 1 && back.get(0).format().equals(odd.format()) && back.get(0).name.equals(odd.name), "saved " + back.size());
        T.ok(KeyBinds.parse("").size() == 2, "ready-made sets");
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        StringBuilder codes = new StringBuilder("KEYS");
        for (Object[] g : KeyBinds.CHOICES) for (int i = 2; i < g.length; i += 2) {
            T.ok(seen.add((Integer) g[i]), "listed twice " + g[i - 1]);
            if ((Integer) g[i] < 0x100) codes.append(' ').append(g[i]);
        }
        for (KeyBinds r : new KeyBinds[]{KeyBinds.wasd(), KeyBinds.arrows()})
            for (int c : r.codes) T.ok(c == 0 || seen.contains(c), "ready-made uses a listed key " + c);
        System.out.println(codes);   // run.sh checks that the PC app knows each one
    }

    private static boolean has(int code) {
        for (int i = 0; i < 48; i += 8) if ((got.keys >> i & 255) == code) return true;
        return false;
    }
}

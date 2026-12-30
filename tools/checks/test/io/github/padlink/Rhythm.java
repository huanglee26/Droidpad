package io.github.padlink;

import java.util.ArrayList;
import java.util.List;

/** Checks for the Rhythm layout: lanes, chords, slides, quick repeats and its own keys. */
final class Rhythm {
    private static final int W = 2400, H = 1080;

    private static List<PadLayout.Item> lanes(PadLayout l) {
        List<PadLayout.Item> all = new ArrayList<>();
        for (PadLayout.Item i : l.items) if (i.kind == PadLayout.LANE) all.add(i);
        return all;
    }

    static void run(int[][] sizes) throws Exception {
        PadState g = new PadState();
        List<Integer> seen = new ArrayList<>();
        for (int style = 0; style < 3; style++) for (int n = 2; n <= 6; n += 2) for (int[] s : sizes) {
            Taps.Prefs prefs = new Taps.Prefs();
            prefs.edit().putInt("lanes", n).apply();
            PadView v = new PadView(null, style, PadLayout.RHYTHM, false, false, true, true, g::set);
            v.setStore(new LayoutStore(prefs));
            v.onSizeChanged(s[0], s[1], 0, 0);
            PadLayout l = new PadLayout(style, PadLayout.RHYTHM, s[0], s[1], true, n);
            List<PadLayout.Item> all = lanes(l);
            String w = "rhythm " + style + " " + n + " " + s[0] + "x" + s[1];
            T.ok(all.size() == n, w + " lanes");
            // the whole area below the top row plays, borders included, always exactly one lane, left to right
            for (float y = all.get(0).y - all.get(0).hh; y < s[1]; y += s[1] / 9f) {
                int last = -1;
                for (float x = 0; x < s[0]; x += s[0] / 97f) {
                    v.onTouchEvent(T.ev(0, 0, x, y));
                    int at = -1;
                    for (int k = 0; k < n; k++) if (g.buttons == all.get(k).mask) at = k;
                    T.ok(at >= last && at >= 0, w + " no dead spot at " + x + "," + y + " " + g.buttons);
                    last = at;
                    v.onTouchEvent(T.ev(1, 0, x, y));
                }
                T.ok(last == n - 1, w + " reaches the last lane");
            }
            for (PadLayout.Item i : l.items) if (i.kind == PadLayout.BUTTON || i.kind == PadLayout.FACE) {
                T.d(v, i); T.ok(g.buttons == i.mask, w + " menu button " + i.label); T.u(v, i);
            }
        }

        PadView v = new PadView(null, PadLayout.XBOX, PadLayout.RHYTHM, false, false, true, true, p -> { g.set(p); seen.add(p.buttons); });
        Taps.Prefs prefs = new Taps.Prefs();
        prefs.edit().putInt("game", PadLayout.RHYTHM).apply();
        v.setStore(new LayoutStore(prefs));
        v.onSizeChanged(W, H, 0, 0);
        List<PadLayout.Item> a = lanes(new PadLayout(PadLayout.XBOX, PadLayout.RHYTHM, W, H, true));
        int m0 = a.get(0).mask, m1 = a.get(1).mask, m2 = a.get(2).mask, m3 = a.get(3).mask;
        float x0 = a.get(0).x, x1 = a.get(1).x, x2 = a.get(2).x, x3 = a.get(3).x, y = a.get(0).y;

        // all four at once, then one let go while the others hold
        v.onTouchEvent(T.ev(0, 0, x0, y));
        v.onTouchEvent(T.ev(5, 1, x0, y, x1, y));
        v.onTouchEvent(T.ev(5, 2, x0, y, x1, y, x2, y));
        v.onTouchEvent(T.ev(5, 3, x0, y, x1, y, x2, y, x3, y));
        T.ok(g.buttons == (m0 | m1 | m2 | m3), "chord");
        v.setStatus(Link.Status.CONNECTED, "Wi-Fi  4 ms");
        T.shot(v, new int[]{W, H}, "rhythm_4");
        v.onTouchEvent(T.ev(6, 1, x0, y, x1, y, x2, y, x3, y));
        T.ok(g.buttons == (m0 | m2 | m3), "one up, holds stay");
        v.onTouchEvent(T.ev(3, 0, 0, 0));
        T.ok(g.buttons == 0, "cancel");

        // sliding, without flicker on a border
        v.onTouchEvent(T.ev(0, 0, x0, y));
        float border = (x0 + x1) / 2;
        seen.clear();
        for (int i = 0; i < 20; i++) v.onTouchEvent(T.ev(2, 0, border + (i % 2 == 0 ? 12 : -12), y));
        T.ok(seen.size() <= 1, "steady on the border " + seen);
        v.onTouchEvent(T.ev(2, 0, x1, y)); T.ok(g.buttons == m1, "slides");
        v.onTouchEvent(T.ev(2, 0, x3, y)); T.ok(g.buttons == m3, "slides far");
        v.onTouchEvent(T.ev(1, 0, x3, y)); T.ok(g.buttons == 0, "slide ends");

        // two fingers taking turns on one lane: each tap is a new press, and other lanes don't notice
        v.onTouchEvent(T.ev(0, 0, x2, y));
        v.onTouchEvent(T.ev(5, 1, x2, y, x0, y));
        seen.clear();
        v.onTouchEvent(T.ev(5, 2, x2, y, x0, y, x2 + 90, y));
        T.ok(g.buttons == m0, "gap");
        v.onTouchEvent(T.ev(6, 0, x2, y, x0, y, x2 + 90, y));
        v.runQ();
        T.ok(g.buttons == (m0 | m2) && seen.equals(java.util.Arrays.asList(m0, m0 | m2)), "pressed again " + seen);
        v.releaseAll();
        T.ok(g.buttons == 0 && v.q.isEmpty(), "released");

        // the menu needs a hold here, and changes the lanes
        PadLayout.Item gear = null, lane = null;
        for (PadLayout.Item i : new PadLayout(PadLayout.XBOX, PadLayout.RHYTHM, W, H, true).items) if (i.kind == PadLayout.TOGGLE) gear = i;
        T.d(v, gear); T.ok(v.controllerShown(), "a brush of the slider button does nothing"); T.u(v, gear); v.runQ();
        T.ok(v.controllerShown(), "let go in time");
        T.d(v, gear); v.runQ(); T.ok(!v.controllerShown(), "held"); T.u(v, gear);
        T.shot(v, new int[]{W, H}, "menu_rhythm");
        for (PadLayout.Item i : new PadLayout(PadLayout.MENU, PadLayout.RHYTHM, W, H, true).items) if (i.kind == PadLayout.TOGGLE && i.mask == PadLayout.TO_LANES) lane = i;
        T.d(v, lane); T.u(v, lane);
        T.ok(prefs.getInt("lanes", 0) == 6 && !v.controllerShown(), "six lanes, menu stays");
        v.show(PadLayout.TO_PAD);
        KeyBinds keys = KeyBinds.current(prefs);
        v.setBinds(keys);
        T.shot(v, new int[]{W, H}, "rhythm_6_keys");
        String typed = "";
        for (PadLayout.Item i : lanes(new PadLayout(PadLayout.XBOX, PadLayout.RHYTHM, W, H, true, 6))) typed += KeyBinds.nameOf(keys.get(i.mask));
        T.ok(typed.equals("SDFJKL"), "keys " + typed);

        // each game type keeps its own set, also after changes and deleting
        List<KeyBinds> sets = KeyBinds.load(prefs);
        T.ok(sets.size() == 3 && KeyBinds.chosen(prefs, sets) == 2, "Rhythm set picked by itself");
        prefs.edit().putInt("game", 0).apply();
        T.ok(KeyBinds.current(prefs).name.equals("WASD and mouse"), "others keep theirs");
        KeyBinds.store(prefs, sets, 1);
        prefs.edit().putInt("game", PadLayout.RHYTHM).apply();
        T.ok(KeyBinds.current(prefs).name.equals("Rhythm") && KeyBinds.load(prefs).size() == 3, "not added twice");
        sets.remove(0); KeyBinds.deleted(prefs, 0); KeyBinds.store(prefs, sets, 1);
        T.ok(KeyBinds.current(prefs).name.equals("Rhythm"), "still Rhythm after deleting another");
        prefs.edit().putInt("game", 0).apply();
        T.ok(KeyBinds.current(prefs).name.equals("Arrow keys"), "and the other choice still fits");
        // Someone who already had sets keeps them
        Taps.Prefs old = new Taps.Prefs();
        old.edit().putString("binds", KeyBinds.arrows().format()).apply();
        T.ok(KeyBinds.load(old).size() == 2 && KeyBinds.current(old).name.equals("Arrow keys"), "older sets stay");

        // moved lanes belong to their number of lanes
        LayoutStore store = new LayoutStore(prefs);
        PadView small = new PadView(null, PadLayout.XBOX, PadLayout.RHYTHM, false, false, true, true, g::set);
        store.lanes(4); small.setStore(store); small.onSizeChanged(W, H, 0, 0);
        small.show(PadLayout.TO_EDIT);
        small.onTouchEvent(T.ev(0, 0, x0, y)); small.onTouchEvent(T.ev(2, 0, x0 + 300, y)); small.onTouchEvent(T.ev(1, 0, x0 + 300, y));
        T.ok(!store.load(0, 104).isEmpty() && store.load(0, 106).isEmpty() && store.load(0, PadLayout.RHYTHM).isEmpty(), "own places");
    }
}

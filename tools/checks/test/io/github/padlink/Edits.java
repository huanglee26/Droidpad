package io.github.padlink;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Checks for moving and resizing controls, and for switching game type while playing. */
final class Edits {
    private static final int W = 2400, H = 1080;

    /** Keeps everything in memory, like the app's preferences. */
    private static final class Memory extends LayoutStore {
        final Map<String, String> saved = new HashMap<>();
        int game = -1, saves;
        Memory() { super(null); }
        @Override LayoutEdits load(int s, int g) { return LayoutEdits.parse(saved.getOrDefault(LayoutEdits.prefKey(s, g), "")); }
        @Override void save(int s, int g, LayoutEdits e) { saves++; saved.put(LayoutEdits.prefKey(s, g), e.format()); }
        boolean swipe;
        int lanes = 4;
        @Override int lanes() { return lanes; }
        @Override void lanes(int n) { lanes = n; }
        @Override boolean swipe() { return swipe; }
        @Override void swipe(boolean on) { swipe = on; }
        @Override void picked(int g) { game = g; }
    }

    private static void down(PadView v, float x, float y) { v.onTouchEvent(T.ev(0, 0, x, y)); }
    private static void move(PadView v, float x, float y) { v.onTouchEvent(T.ev(2, 0, x, y)); }
    private static void up(PadView v, float x, float y) { v.onTouchEvent(T.ev(1, 0, x, y)); }
    private static void tap(PadView v, PadLayout.Item i) { down(v, i.x, i.y); up(v, i.x, i.y); }

    private static PadLayout.Item item(PadLayout l, int kind, int mask) {
        for (PadLayout.Item i : l.items) if (i.kind == kind && i.mask == mask) return i;
        throw new AssertionError(kind + "." + mask);
    }

    static void run(int[][] sizes) throws Exception {
        placing(sizes);
        PadState[] got = {new PadState()};
        Memory store = new Memory();
        int[] switched = {0};
        PadView v = new PadView(null, PadLayout.XBOX, PadLayout.STANDARD, false, false, true, true, s -> got[0].set(s));
        v.setStore(store);
        v.setOnGame(() -> switched[0]++);
        v.onSizeChanged(W, H, 0, 0);
        PadLayout plain = new PadLayout(PadLayout.XBOX, PadLayout.STANDARD, W, H, true);
        PadLayout menu = new PadLayout(PadLayout.MENU, 0, W, H, true);
        PadLayout.Item gear = item(plain, PadLayout.TOGGLE, PadLayout.TO_MENU), a = item(plain, PadLayout.FACE, PadState.SOUTH);
        float u = plain.unit;

        // a held button is let go when the menu opens
        down(v, a.x, a.y);
        v.onTouchEvent(T.ev(5, 1, a.x, a.y, gear.x, gear.y));
        T.ok(got[0].buttons == 0 && !v.controllerShown(), "menu lets go");
        v.onTouchEvent(T.ev(6, 1, a.x, a.y, gear.x, gear.y));
        up(v, a.x, a.y);
        T.shot(v, new int[]{W, H}, "menu");
        tap(v, item(menu, PadLayout.TOGGLE, PadLayout.TO_EDIT));

        // drag the face buttons as one, without pressing them
        down(v, a.x, a.y);
        move(v, a.x + u, a.y);
        up(v, a.x + u, a.y);
        T.ok(store.saves == 0, "a tap doesn't nudge");
        down(v, a.x, a.y);
        move(v, a.x - 10 * u, a.y + 5 * u);
        T.ok(got[0].buttons == 0, "editing presses nothing");
        up(v, a.x - 10 * u, a.y + 5 * u);
        T.ok("face=-100:50:100".equals(store.saved.get("edits.0.0")), "saved " + store.saved);
        for (int i = 0; i < 3; i++) tap(v, plain.tools.get(PadLayout.SMALLER));
        T.ok("face=-100:50:70".equals(store.saved.get("edits.0.0")), "smaller " + store.saved);

        // dragging far past the edge stops there and comes straight back
        PadLayout.Item stick = item(plain, PadLayout.STICK_L, 0);
        down(v, stick.x, stick.y);
        move(v, -3000, stick.y);
        T.shot(v, new int[]{W, H}, "editing");
        up(v, -3000, stick.y);
        PadLayout now = new PadLayout(PadLayout.XBOX, PadLayout.STANDARD, W, H, true);
        now.apply(store.load(0, 0));
        PadLayout.Item edge = item(now, PadLayout.STICK_L, 0);
        T.ok(Math.abs(edge.x - edge.hw) < u, "stops at the edge " + edge.x);

        // done: moved buttons work where they are now, and nowhere else
        tap(v, plain.tools.get(PadLayout.FINISH));
        T.ok(v.controllerShown(), "done");
        PadLayout.Item b = item(now, PadLayout.FACE, PadState.SOUTH);
        down(v, b.x, b.y);
        T.ok(got[0].buttons == PadState.SOUTH, "moved button works " + got[0].buttons);
        up(v, b.x, b.y);
        T.shot(v, new int[]{W, H}, "edited");

        // another game type, on the same view
        tap(v, gear);
        tap(v, item(menu, PadLayout.GAME, PadLayout.FIGHTING));
        T.ok(v.controllerShown() && store.game == PadLayout.FIGHTING && switched[0] == 1, "switched");
        PadLayout fight = new PadLayout(PadLayout.XBOX, PadLayout.FIGHTING, W, H, true);
        PadLayout.Item r2 = item(fight, PadLayout.FACE, PadState.R2);
        down(v, r2.x, r2.y);
        T.ok(got[0].rt == 255, "new layout live");
        up(v, r2.x, r2.y);
        tap(v, gear);
        tap(v, item(menu, PadLayout.GAME, PadLayout.STANDARD));
        down(v, b.x, b.y);
        T.ok(got[0].buttons == PadState.SOUTH, "changes kept after switching back");
        up(v, b.x, b.y);

        // reset needs a second tap
        tap(v, gear);
        tap(v, item(menu, PadLayout.TOGGLE, PadLayout.TO_EDIT));
        tap(v, plain.tools.get(PadLayout.RESET));
        T.ok(!store.saved.get("edits.0.0").isEmpty(), "reset asks");
        tap(v, plain.tools.get(PadLayout.RESET));
        T.ok(store.saved.get("edits.0.0").isEmpty(), "reset");

        LayoutEdits odd = LayoutEdits.parse("junk;=;a=1:2;b=x:1:1;2.0=5:-6:9999;" + "3.0=1:1");
        T.ok(odd.format().equals("2.0=5:-6:200"), "damaged edits skipped " + odd.format());
    }

    /** Wild changes on every layout and screen must leave everything on screen, tappable, and off the top strip. */
    private static void placing(int[][] sizes) {
        Random r = new Random(5);
        for (int style = 0; style < 3; style++) for (int game = 0; game < PadLayout.GAMES; game++) for (int[] s : sizes) for (int n = 0; n < 40; n++) {
            PadLayout l = new PadLayout(style, game, s[0], s[1], n % 2 == 0);
            PadLayout.Item gear = item(l, PadLayout.TOGGLE, PadLayout.TO_MENU);
            LayoutEdits e = new LayoutEdits();
            for (PadLayout.Item i : l.items)
                if (!l.id(i).isEmpty()) e.put(l.id(i), r.nextInt(4001) - 2000, r.nextInt(2001) - 1000, r.nextInt(300));
            int count = l.items.size();
            l.apply(e);
            String w = "edit " + style + game + " " + s[0] + "x" + s[1];
            T.ok(l.items.size() == count && l.items.contains(gear), w + " nothing lost");
            for (PadLayout.Item i : l.items) {
                T.ok(i.x - i.hw >= -.5f && i.x + i.hw <= s[0] + .5f && i.y - i.hh >= -.5f && i.y + i.hh <= s[1] + .5f, w + " offscreen " + i.label);
                if (i == gear) continue;
                T.ok(Math.min(i.hw, i.hh) >= 2.5f * l.unit, w + " too small " + i.label);
                for (PadLayout.Item t : l.tools) T.ok(Math.abs(i.x - t.x) >= i.hw + t.hw - .5f || Math.abs(i.y - t.y) >= i.hh + t.hh - .5f, w + " under the tools " + i.label);
            }
        }
    }
}

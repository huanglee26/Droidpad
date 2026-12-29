package io.github.padlink;

import android.hardware.input.InputManagerGlobal;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** Checks for controller buttons that touch the screen. */
final class Taps {
    private static final int W = 2400, H = 1080;

    /** Behaves like Android's input system: any impossible sequence is an error. */
    private static final class Screen implements Fingers.Out {
        final TreeMap<Integer, float[]> down = new TreeMap<>();
        int events, downs;
        @Override public void event(int action, int at, int[] ids, float[] p) {
            events++;
            for (int i = 1; i < ids.length; i++) T.ok(ids[i] > ids[i - 1], "ids in order");
            boolean adds = action == Fingers.DOWN || action == Fingers.POINTER_DOWN;
            T.ok((action == Fingers.DOWN) == (adds && down.isEmpty()), "first finger is DOWN, others aren't " + action);
            if (action == Fingers.UP) T.ok(down.size() == 1, "last finger is UP");
            if (action == Fingers.POINTER_UP) T.ok(down.size() > 1, "other fingers stay");
            T.ok(ids.length == down.size() + (adds ? 1 : 0), "every finger is in every event");
            for (int i = 0; i < ids.length; i++) {
                if (adds && i == at) T.ok(!down.containsKey(ids[i]), "not down twice"); else T.ok(down.containsKey(ids[i]), "known finger");
                if (action == Fingers.MOVE || adds && i == at) down.put(ids[i], new float[]{p[2 * i], p[2 * i + 1]});
                else T.ok(down.get(ids[i])[0] == p[2 * i] && down.get(ids[i])[1] == p[2 * i + 1], "only MOVE moves");
            }
            if (adds) downs++;
            if (action == Fingers.UP || action == Fingers.POINTER_UP) down.remove(ids[at]);
            if (action == Fingers.CANCEL) down.clear();
        }
    }

    private static final class Prefs implements android.content.SharedPreferences {
        final Map<String, Object> all = new HashMap<>();
        public int getInt(String k, int d) { return (Integer) all.getOrDefault(k, d); }
        public boolean getBoolean(String k, boolean d) { return (Boolean) all.getOrDefault(k, d); }
        public String getString(String k, String d) { return (String) all.getOrDefault(k, d); }
        public Editor edit() {
            return new Editor() {
                public Editor putInt(String k, int v) { all.put(k, v); return this; }
                public Editor putString(String k, String v) { all.put(k, v); return this; }
                public Editor putBoolean(String k, boolean v) { all.put(k, v); return this; }
                public void apply() { }
            };
        }
    }

    private static void ticks(int n, int ms) {
        for (int i = 0; i < n; i++) { T.adv(ms); android.os.Handler.run(); }
    }

    static void run() throws Exception {
        android.os.Handler.q.clear();
        playing();
        editing();
        helper();
    }

    private static void playing() {
        Screen s = new Screen();
        Fingers f = new Fingers(s);
        TapPlayer player = new TapPlayer(f::frame);
        TapMap m = TapMap.parse("0:7500:8000:10;7:9000:6000:10;18:2000:7000:10;19:7000:4000:8");
        T.ok(m.spots.size() == 4 && m.format().equals("0:7500:8000:10;7:9000:6000:10;18:2000:7000:10;19:7000:4000:8"), "saved spots");
        T.ok(TapMap.parse("junk;0:1;99:1:1:1;0:x:1:1;1:-5:99999:99;1:3:3:3").format().equals("1:0:10000:20"), "damaged spots skipped");
        player.setMap(m);
        player.setScreen(W, H);
        PadState p = new PadState();

        // buttons, including a trigger that only reports its pull
        p.buttons = PadState.SOUTH; p.rt = 200;
        player.update(p);
        T.ok(s.down.size() == 2 && s.down.get(0)[0] == 1800 && s.down.get(0)[1] == 864 && s.down.get(7)[0] == 2160, "two taps");
        p.buttons = PadState.EAST;   // not placed
        player.update(p);
        T.ok(s.down.size() == 1 && s.down.containsKey(7), "only placed buttons");
        p.clear(); player.update(p);
        T.ok(s.down.isEmpty() && android.os.Handler.q.isEmpty(), "all up, no timer");

        // movement: lands in the middle, then slides, and stays put without more events
        p.lx = 32767; player.update(p);
        T.ok(s.down.get(18)[0] == 480 && s.down.get(18)[1] == 756, "lands in the middle");
        ticks(1, 8);
        T.ok(Math.abs(s.down.get(18)[0] - 480 - 129.6) < 1.5 && s.down.get(18)[1] == 756, "slides right " + s.down.get(18)[0]);
        int before = s.events; ticks(20, 8);
        T.ok(s.events == before && android.os.Handler.q.isEmpty(), "held still");
        p.lx = 0; p.ly = 32767; player.update(p);
        T.ok(s.down.get(18)[1] < 640 && s.downs == 3, "up is up, same finger");
        p.clear(); player.update(p);
        T.ok(s.down.isEmpty(), "movement ends");

        // aiming covers the same distance at 60 and 120 ticks a second, lifts at the edge, and never leaves the screen
        double[] far = new double[2];
        for (int k = 0; k < 2; k++) {
            p.rx = 16000; player.update(p);
            double last = -1; int downs = s.downs;
            for (int i = 0; i < (k == 0 ? 60 : 120); i++) {
                ticks(1, k == 0 ? 16 : 8);
                float[] at = s.down.get(19);
                if (at == null || downs != s.downs) { last = at == null ? -1 : at[0]; downs = s.downs; continue; }
                if (last >= 0) far[k] += at[0] - last;
                last = at[0];
                T.ok(Math.abs(at[0] - 1680) <= 0.23f * H && at[1] == 432, "aim stays near its place");
            }
            p.rx = 0; player.update(p); ticks(20, 8);
            T.ok(s.down.isEmpty() && android.os.Handler.q.isEmpty(), "aim lifts and rests");
        }
        T.ok(far[0] > 200 && Math.abs(far[0] - far[1]) < far[0] * 0.12, "same speed at any rate " + far[0] + " " + far[1]);
        int downs = s.downs;
        p.rx = 32767; p.buttons = PadState.SOUTH; player.update(p); ticks(150, 8);
        T.ok(s.downs - downs > 4 && s.down.containsKey(0), "swipes again and again while firing " + (s.downs - downs));

        // turning the phone, changing the set and stopping never leave a finger behind
        player.setScreen(H, W); T.ok(s.down.isEmpty(), "turned");
        player.update(p); player.setMap(m); T.ok(s.down.isEmpty(), "new set");
        player.update(p); player.release(); T.ok(s.down.isEmpty() && android.os.Handler.q.isEmpty(), "released");

        // wild input on a full map
        TapMap all = new TapMap();
        for (int i = 0; i < TapMap.INPUTS; i++) { TapMap.Spot q = all.add(i); q.x = i * 520; q.y = i % 2 * TapMap.WHOLE; }
        player.setMap(all);
        Random r = new Random(8);
        for (int i = 0; i < 20000; i++) {
            p.buttons = r.nextInt(1 << 18) & r.nextInt(1 << 18);
            p.lx = r.nextInt(65535) - 32767; p.ly = r.nextInt(65535) - 32767;
            p.rx = r.nextInt(3) == 0 ? 0 : r.nextInt(65535) - 32767; p.ry = 0; p.lt = r.nextInt(256);
            player.update(p);
            T.ok(s.down.size() <= 10, "at most ten fingers");
            for (float[] at : s.down.values()) T.ok(at[0] >= 1 && at[1] >= 1 && at[0] < H && at[1] < W, "on the screen");
            ticks(r.nextInt(3), 8);
        }
        player.release();
        T.ok(s.down.isEmpty(), "wild input ends clean");
    }

    private static void editing() throws Exception {
        Prefs prefs = new Prefs();
        int[] done = {0};
        TapEditView v = new TapEditView(null, prefs, () -> done[0]++);
        v.cy = 60;   // a status bar or camera hole keeps the view from covering everything
        v.setScreen(W, H);
        v.onSizeChanged(W, H - 60, 0, 0);
        PadState p = new PadState();
        p.buttons = PadState.EAST;
        v.open(p); v.controller(p);
        T.ok(!prefs.all.containsKey("taps.0"), "a button already held isn't a press");
        shot(v, "taps_empty");
        p.buttons = 0; v.controller(p); p.buttons = PadState.SOUTH; v.controller(p);
        T.ok(TapEditView.load(prefs).find(0) != null, "press adds a spot");
        // drag it to 2000, 800 on the real screen
        TapMap.Spot a = TapEditView.load(prefs).find(0);
        float x = a.x / 10000f * W, y = a.y / 10000f * H - 60;
        v.onTouchEvent(T.ev(0, 0, x, y)); v.onTouchEvent(T.ev(2, 0, 2000, 740)); v.onTouchEvent(T.ev(1, 0, 2000, 740));
        a = TapEditView.load(prefs).find(0);
        T.ok(Math.abs(a.x / 10000f * W - 2000) < 1 && Math.abs(a.y / 10000f * H - 800) < 1, "lands where it was dropped " + a.x + "," + a.y);
        p.buttons = 0; p.lx = 30000; v.controller(p); p.lx = 0; p.rx = 30000; v.controller(p); p.rx = 0; p.rt = 255; v.controller(p); p.rt = 0; v.controller(p);
        TapMap m = TapEditView.load(prefs);
        T.ok(m.spots.size() == 4 && m.find(TapMap.MOVE) != null && m.find(TapMap.AIM) != null && m.find(7) != null, "sticks and trigger");
        TapMap.Spot rt = m.find(7);
        drag(v, rt, 2250, 540);
        // the bar moves away when something is dropped near it
        p.buttons = PadState.L1; v.controller(p); p.buttons = 0; v.controller(p);
        drag(v, TapEditView.load(prefs).find(4), 1200, 90);
        // the movement stick can be sized; a button can't
        p.lx = 30000; v.controller(p); p.lx = 0; v.controller(p);
        int size = TapEditView.load(prefs).find(TapMap.MOVE).size;
        press(v, 2, true); press(v, 2, true);
        T.ok(TapEditView.load(prefs).find(TapMap.MOVE).size == size + 2, "bigger");
        shot(v, "taps_editing");
        p.buttons = PadState.L1; v.controller(p); p.buttons = 0; v.controller(p);
        press(v, 2, true); T.ok(TapEditView.load(prefs).find(4).size == 10, "buttons have no size");
        press(v, 3, true); T.ok(TapEditView.load(prefs).find(4) == null, "removed");
        // sets are separate and remembered
        press(v, 0, true); T.ok(prefs.getInt("tapSet", 0) == 1 && TapEditView.load(prefs).spots.isEmpty(), "second set is empty");
        for (int i = 0; i < 4; i++) press(v, 0, true);
        T.ok(prefs.getInt("tapSet", 0) == 0 && TapEditView.load(prefs).spots.size() == 4, "back to the first");
        press(v, 4, true); T.ok(done[0] == 1, "done");
        // small and upright screens
        TapEditView small = new TapEditView(null, prefs, () -> { });
        small.setScreen(720, 1280); small.onSizeChanged(720, 1280, 0, 0);
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(720, 1280, 1);
        small.onDraw(new android.graphics.Canvas(im.createGraphics()));
        javax.imageio.ImageIO.write(im, "png", new java.io.File(System.getProperty("shots") + "/taps_upright.png"));
    }

    private static void drag(TapEditView v, TapMap.Spot s, float x, float y) {
        v.onTouchEvent(T.ev(0, 0, s.x / 10000f * W, s.y / 10000f * H - 60));
        v.onTouchEvent(T.ev(2, 0, x, y)); v.onTouchEvent(T.ev(1, 0, x, y));
    }

    private static void press(TapEditView v, int button, boolean low) {
        float u = (H - 60) / 100f, x = W / 2f + (button - 2) * 17 * u, y = low ? H - 60 - 8.5f * u : 8.5f * u;
        v.onTouchEvent(T.ev(0, 0, x, y)); v.onTouchEvent(T.ev(1, 0, x, y));
    }

    /** Over something that looks like a bright game. */
    private static void shot(TapEditView v, String name) throws Exception {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(W, H - 60, 1);
        java.awt.Graphics2D g = im.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x9fd8ff), 0, H, new java.awt.Color(0xf4fff0)));
        g.fillRect(0, 0, W, H);
        v.onDraw(new android.graphics.Canvas(g));
        javax.imageio.ImageIO.write(im, "png", new java.io.File(System.getProperty("shots") + "/" + name + ".png"));
    }

    /** From the app, through the helper's messages, to real touch events. */
    private static void helper() throws Exception {
        TouchInjector t = new TouchInjector();
        InputManagerGlobal.got.clear();
        t.frame(new int[]{0, 10, 20}); t.frame(new int[]{0, 10, 20, 18, 30, 40}); t.frame(new int[]{0, 10, 20}); t.cancel();
        int[] want = {0, 5 | 1 << 8, 6 | 1 << 8, 3};
        T.ok(InputManagerGlobal.got.size() == 4, "four events");
        for (int i = 0; i < 4; i++) T.ok(InputManagerGlobal.got.get(i).a == want[i], "action " + i + " " + InputManagerGlobal.got.get(i).a);
        T.ok(InputManagerGlobal.got.get(1).id[1] == 18 && InputManagerGlobal.got.get(1).x[1] == 30, "which finger and where");

        Object[] seen = new Object[2];
        android.os.Binder fake = new android.os.Binder() {
            @Override protected boolean onTransact(int c, android.os.Parcel d, android.os.Parcel r, int f) {
                if (c == PhoneHelper.START) { d.readStrongBinder(); seen[0] = d.readInt(); r.writeInt(0); }
                else if (c == PhoneHelper.FINGERS) seen[1] = d.createIntArray();
                else T.ok(false, "no controller messages in tap mode");
                return true;
            }
        };
        PhoneLink l = new PhoneLink(new android.content.Context() {
            @Override public android.content.pm.PackageManager getPackageManager() {
                return new android.content.pm.PackageManager() {
                    @Override public android.content.pm.PackageInfo getPackageInfo(String a, int b) { return new android.content.pm.PackageInfo(); }
                };
            }
        }, new PhoneLink.Controllers() {
            public void added(int i, String n, int[] f) { }
            public void events(int i, int[] e) { }
            public void removed(int i) { }
        }, true);
        l.start();
        rikka.shizuku.Shizuku.c.onServiceConnected(null, fake);
        l.fingers(new int[]{7, 1, 2});
        l.update(new PadState());
        T.ok(seen[0].equals(1) && ((int[]) seen[1])[0] == 7, "helper gets taps");
        l.stop();
    }
}

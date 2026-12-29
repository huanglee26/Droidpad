package io.github.padlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Lies over the game to place what each controller button touches. Press a button, then drag its circle. */
class TapEditView extends View {
    private static final int INK = Color.parseColor("#F4F6FA"), DARK = Color.parseColor("#12151C");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#B9C2D3"), ACCENT = Color.parseColor("#F2B84B");
    private static final int SHADE = 0x73000000, INSIDE = 0xB0262C38;
    private static final int SET = 0, LESS = 1, MORE = 2, REMOVE = 3, DONE = 4;

    private final SharedPreferences prefs;
    private final int style;
    private final Runnable done;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int[] corner = new int[2];
    private TapMap map;
    private int set, width, height, screenW, screenH;
    private TapMap.Spot selected;
    private boolean barLow, dragging;
    private float grabX, grabY;
    private int before;
    private boolean stickBefore, aimBefore;

    TapEditView(Context c, SharedPreferences prefs, Runnable done) {
        super(c);
        this.prefs = prefs; this.done = done;
        style = prefs.getInt("layout", 0);
        reload();
    }

    static TapMap load(SharedPreferences prefs) { return TapMap.parse(prefs.getString(TapMap.prefKey(chosen(prefs)), "")); }

    private static int chosen(SharedPreferences prefs) { return Math.max(0, Math.min(TapMap.SETS - 1, prefs.getInt("tapSet", 0))); }

    /** Starts fresh each time it opens. Buttons already held don't count as pressed. */
    void open(PadState held) {
        reload();
        before = held.buttons | (held.lt > 60 ? PadState.L2 : 0) | (held.rt > 60 ? PadState.R2 : 0);
        stickBefore = aimBefore = true;
    }

    private void reload() {
        set = chosen(prefs);
        map = load(prefs);
        selected = null; dragging = false;
        invalidate();
    }

    void setScreen(int w, int h) { screenW = w; screenH = h; }

    private void save() { prefs.edit().putString(TapMap.prefKey(set), map.format()).putInt("tapSet", set).apply(); }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { width = w; height = h; }

    // ---- places. Spots are parts of the whole screen, and this view may not cover all of it ----

    private float unit() { return Math.min(width, height) / 100f; }
    private float x(TapMap.Spot s) { return (float) s.x / TapMap.WHOLE * screenW - corner[0]; }
    private float y(TapMap.Spot s) { return (float) s.y / TapMap.WHOLE * screenH - corner[1]; }

    private float radius(TapMap.Spot s) {
        return s.input == TapMap.MOVE ? Math.min(screenW, screenH) * s.size * 0.012f : s.input == TapMap.AIM ? 22 * unit() : 6.5f * unit();
    }

    private void bar(int button) {
        float u = unit(), each = Math.min(17 * u, (width - 8 * u) / 5), left = width / 2f + (button - 2.5f) * each;
        float top = barLow ? height - 14 * u : 3 * u;
        rect.set(left + 0.6f * u, top, left + each - 0.6f * u, top + 11 * u);
    }

    // ---- the controller picks what to place ----

    void controller(PadState s) {
        int held = s.buttons | (s.lt > 60 ? PadState.L2 : 0) | (s.rt > 60 ? PadState.R2 : 0), fresh = held & ~before;
        before = held;
        if (fresh != 0) pick(Integer.numberOfTrailingZeros(fresh));
        boolean stick = Math.hypot(s.lx, s.ly) > 22000, aim = Math.hypot(s.rx, s.ry) > 22000;
        if (stick && !stickBefore) pick(TapMap.MOVE);
        if (aim && !aimBefore) pick(TapMap.AIM);
        stickBefore = stick; aimBefore = aim;
    }

    private void pick(int input) {
        selected = map.add(input);
        save();
        invalidate();
    }

    // ---- touch ----

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(0), y = e.getY(0);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getLocationOnScreen(corner);
                for (int i = 0; i < 5; i++) {
                    bar(i);
                    if (x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom) { press(i); return true; }
                }
                TapMap.Spot best = null;
                double near = Double.MAX_VALUE;
                for (TapMap.Spot s : map.spots) {
                    double far = Math.hypot(x - x(s), y - y(s));
                    // By their middles, because the big circles would swallow the buttons inside them.
                    if (far < Math.max(radius(s), 9 * unit()) && far < near) { near = far; best = s; }
                }
                selected = best;
                dragging = best != null;
                if (dragging) { grabX = x(best) - x; grabY = y(best) - y; }
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging || screenW == 0) break;
                selected.x = part(x + grabX + corner[0], screenW);
                selected.y = part(y + grabY + corner[1], screenH);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    save();
                    // Get out of the way, so everything under the bar can be reached too.
                    if (y(selected) < 20 * unit()) barLow = true;
                    else if (y(selected) > height - 20 * unit()) barLow = false;
                }
                dragging = false;
        }
        invalidate();
        return true;
    }

    private static int part(float at, int of) { return Math.max(0, Math.min(TapMap.WHOLE, Math.round(at / of * TapMap.WHOLE))); }

    private void press(int button) {
        if (button == DONE) { save(); done.run(); return; }
        if (button == SET) {
            save();
            prefs.edit().putInt("tapSet", (set + 1) % TapMap.SETS).apply();
            reload();
        } else if (selected != null) {
            if (button == REMOVE) { map.spots.remove(selected); selected = null; }
            else if (sizable()) selected.size = Math.max(TapMap.SMALLEST, Math.min(TapMap.BIGGEST, selected.size + (button == MORE ? 1 : -1)));
            save();
        }
        invalidate();
    }

    private boolean sizable() { return selected != null && selected.input >= TapMap.MOVE; }

    // ---- drawing ----

    @Override protected void onDraw(Canvas c) {
        getLocationOnScreen(corner);
        c.drawColor(SHADE);
        float u = unit();
        for (int pass = 0; pass < 2; pass++) for (TapMap.Spot s : map.spots) {   // large circles first
            if (pass == 0 != s.input >= TapMap.MOVE) continue;
            float x = x(s), y = y(s), r = radius(s);
            boolean on = s == selected;
            fill(pass == 0 ? 0x99262C38 : on ? ACCENT : INSIDE);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(0.6f * u); paint.setColor(on ? ACCENT : EDGE);
            c.drawCircle(x, y, r, paint);
            text(c, TapMap.name(style, s.input), x, y, 5 * u, r * 1.7f, on && pass == 1 ? DARK : on ? ACCENT : INK);
        }
        String[] names = {"Set " + (set + 1), "\u2212", "+", "Remove", "Done"};
        for (int i = 0; i < 5; i++) {
            bar(i);
            boolean off = (i == LESS || i == MORE) && !sizable() || i == REMOVE && selected == null;
            fill(i == DONE ? ACCENT : CARD);
            c.drawRoundRect(rect, 2.5f * u, 2.5f * u, paint);
            text(c, names[i], (rect.left + rect.right) / 2, (rect.top + rect.bottom) / 2, 5 * u, rect.right - rect.left - 3 * u,
                    i == DONE ? DARK : off ? 0xFF8A94A8 : INK);
        }
        String says = selected == null ? "Press a controller button or move a stick, then drag its circle onto the game's button."
                : selected.input == TapMap.MOVE ? "Put this on the game's movement stick. \u2212 and + match its size: " + selected.size
                : selected.input == TapMap.AIM ? "Put this where you swipe to look around. \u2212 and + change the speed: " + selected.size
                : "Drag " + TapMap.name(style, selected.input) + " onto the button it should press.";
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(4.4f * u);
        List<String> lines = new ArrayList<>();
        float wide = 0;
        for (String word : says.split(" ")) {
            String last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
            if (last != null && paint.measureText(last + " " + word) < width - 12 * u) lines.set(lines.size() - 1, last + " " + word);
            else lines.add(word);
            wide = Math.max(wide, paint.measureText(lines.get(lines.size() - 1)));
        }
        float line = 6 * u, tall = line * lines.size() + 2 * u, top = barLow ? height - 15 * u - tall : 15 * u;
        rect.set(width / 2f - wide / 2 - 3 * u, top, width / 2f + wide / 2 + 3 * u, top + tall);
        fill(0xD0000000);
        c.drawRoundRect(rect, 3 * u, 3 * u, paint);
        for (int i = 0; i < lines.size(); i++) text(c, lines.get(i), width / 2f, top + u + line * (i + 0.5f), 4.4f * u, width, INK);
    }

    private void fill(int color) { paint.setStyle(Paint.Style.FILL); paint.setColor(color); }

    private void text(Canvas c, String t, float x, float y, float size, float room, int color) {
        fill(color);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        float wide = paint.measureText(t);
        if (wide > room) paint.setTextSize(size * room / wide);
        c.drawText(t, x, y - (paint.descent() + paint.ascent()) / 2, paint);
    }
}

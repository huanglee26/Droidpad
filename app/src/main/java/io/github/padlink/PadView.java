package io.github.padlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Draws the controller and turns touches into a PadState. */
final class PadView extends View {
    interface Listener { void onPad(PadState s); }

    private static final int BG = Color.parseColor("#12151C"), FILL = Color.parseColor("#262C38");
    private static final int EDGE = Color.parseColor("#59647A"), INK = Color.parseColor("#F4F6FA");
    private static final int PRESSED = Color.parseColor("#F2B84B"), PRESSED_INK = Color.parseColor("#12151C");
    private static final int GREEN = Color.parseColor("#7BE0A0"), BLUE = Color.parseColor("#8FBCFF");
    private static final int RED = Color.parseColor("#FF9A90"), YELLOW = Color.parseColor("#FFE07A");
    private static final int PINK = Color.parseColor("#FFA8DC");

    private static final int MAX = 20;
    private final PadLayout.Item[] held = new PadLayout.Item[MAX];
    private final float[] px = new float[MAX], py = new float[MAX];
    private final PadState state = new PadState(), before = new PadState();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final int style;
    private final boolean analogTriggers, haptics;
    private final Listener listener;
    private PadLayout layout, padLayout, keyLayout;
    /** Modifiers tapped once stay down for the next key, as on the Windows on-screen keyboard. */
    private int latched, modsUsed;
    private final boolean mouse;

    // Touchpad gesture in progress
    private int fingers, mostFingers, shownFingers;
    private boolean travelled, dragging, padPressed;
    private float travel, restX, restY, restWheel;
    private long touchedAt, tappedAt = -1000;
    private final Runnable endClick = () -> { state.mouse = 0; recompute(); };
    private final Runnable startDrag = () -> { dragging = true; state.mouse = PadState.LEFT_CLICK; recompute(); };
    private final Runnable pressPad = () -> { padPressed = true; recompute(); };

    private String status = "";
    private int statusColor = INK;

    PadView(Context c, int style, boolean analogTriggers, boolean haptics, boolean mouse, Listener listener) {
        super(c);
        this.style = style; this.analogTriggers = analogTriggers;
        this.mouse = mouse;
        this.haptics = haptics; this.listener = listener;
    }

    void setStatus(Link.Status s, String text) {
        status = text;
        statusColor = s == Link.Status.CONNECTED ? GREEN : s == Link.Status.ERROR ? RED : YELLOW;
        invalidate();
    }

    void releaseAll() {
        for (int i = 0; i < MAX; i++) held[i] = null;
        resetTouchpad();
        latched = 0;
        recompute();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        boolean typing = keyboardOpen();
        padLayout = new PadLayout(style, w, h, mouse);
        keyLayout = new PadLayout(PadLayout.KEYBOARD, w, h, mouse);
        layout = typing ? keyLayout : padLayout;
        releaseAll();
    }

    boolean keyboardOpen() { return layout != null && layout == keyLayout; }

    void toggleKeyboard() {
        releaseAll();
        layout = keyboardOpen() ? padLayout : keyLayout;
        invalidate();
    }

    private static int modifier(PadLayout.Item i) { return i.mask >= 0xE0 ? 1 << (i.mask - 0xE0) : 0; }

    private void keyDown(PadLayout.Item key) {
        int mod = modifier(key);
        if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (mod == 0) { modsUsed = 255; return; }
        modsUsed &= ~mod;
        if ((latched & mod) != 0) { latched &= ~mod; modsUsed |= mod; }   // second tap lets go
    }

    private void keyUp(PadLayout.Item key) {
        int mod = modifier(key);
        if (mod == 0) latched = 0;
        // Win acts by itself (opens Start), so it never sticks. Hold it to combine it.
        else if ((modsUsed & mod) == 0 && key.mask != 0xE3) latched |= mod;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (layout == null) return true;
        int index = e.getActionIndex(), id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (id < MAX) {
                    px[id] = e.getX(index); py[id] = e.getY(index);
                    held[id] = pick(px[id], py[id]);
                    if (isPad(id)) padDown();
                    else if (held[id] != null && held[id].kind == PadLayout.KEY) keyDown(held[id]);
                    else if (held[id] != null && held[id].kind == PadLayout.TOGGLE) { toggleKeyboard(); return true; }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                float moveX = 0, moveY = 0;
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int p = e.getPointerId(i);
                    if (p < MAX && isPad(p)) { moveX += e.getX(i) - px[p]; moveY += e.getY(i) - py[p]; }
                    if (p < MAX) { px[p] = e.getX(i); py[p] = e.getY(i); }
                }
                if (fingers > 0) padMove(moveX / fingers / layout.unit, moveY / fingers / layout.unit);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id < MAX) {
                    boolean wasPad = isPad(id);
                    if (held[id] != null && held[id].kind == PadLayout.KEY) keyUp(held[id]);
                    held[id] = null;
                    if (wasPad) padUp();
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                for (int i = 0; i < MAX; i++) held[i] = null;
                resetTouchpad();
                latched = 0;
                break;
            default:
                return true;
        }
        recompute();
        return true;
    }

    private boolean isPad(int id) { return held[id] != null && held[id].kind == PadLayout.TOUCHPAD; }

    private void padDown() {
        long now = SystemClock.elapsedRealtime();
        if (++fingers > 1) { mostFingers = Math.max(mostFingers, fingers); removeCallbacks(pressPad); return; }
        mostFingers = 1; travel = 0; travelled = false; touchedAt = now;
        if (now - tappedAt < 250) {
            // Second touch right after a tap: hold the left button, for dragging or double-clicking.
            removeCallbacks(endClick);
            state.mouse = 0;
            postDelayed(startDrag, 30);
        } else if (layout.style == PadLayout.PLAYSTATION) postDelayed(pressPad, 500);
    }

    /** Distances are in layout units, so speed feels the same on every screen. */
    private void padMove(float dx, float dy) {
        float step = (float) Math.hypot(dx, dy);
        travel += step;
        if (!travelled) {
            if (travel < 1.2f) return;   // a resting finger wobbles a little
            travelled = true;
            removeCallbacks(pressPad);
        }
        if (padPressed) return;
        if (fingers == 1 && mostFingers == 1) {
            float gain = 9 + Math.min(24, step * 11);   // slow = precise, fast = far
            restX += dx * gain; restY += dy * gain;
            int x = (int) restX, y = (int) restY;
            restX -= x; restY -= y; state.mx += x; state.my += y;
        } else if (fingers == 2) {
            restWheel += dy * 35;
            int w = (int) restWheel;
            restWheel -= w; state.wheel += w;
        }
    }

    private void padUp() {
        if (--fingers > 0) return;
        long now = SystemClock.elapsedRealtime();
        removeCallbacks(pressPad);
        removeCallbacks(startDrag);
        boolean tap = !travelled && !padPressed && now - touchedAt < 250;
        padPressed = false;
        if (dragging) { dragging = false; state.mouse = 0; }
        else if (tap && mostFingers <= 2) {
            state.mouse = mostFingers == 2 ? PadState.RIGHT_CLICK : PadState.LEFT_CLICK;
            if (mostFingers == 1) tappedAt = now;
            if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            removeCallbacks(endClick);
            postDelayed(endClick, 60);
        }
    }

    private void resetTouchpad() {
        removeCallbacks(pressPad); removeCallbacks(startDrag); removeCallbacks(endClick);
        fingers = 0; dragging = padPressed = false; tappedAt = -1000; state.mouse = 0;
    }

    /** Exact hit first, then the nearest control within a small margin. */
    private PadLayout.Item pick(float x, float y) {
        for (PadLayout.Item i : layout.items) if (i.hit(x, y, 0)) return i;
        PadLayout.Item best = null;
        float bestGap = Float.MAX_VALUE;
        for (PadLayout.Item i : layout.items) {
            if (!i.hit(x, y, 3 * layout.unit)) continue;
            float gap = (float) Math.hypot(x - i.x, y - i.y) - Math.min(i.hw, i.hh);
            if (gap < bestGap) { bestGap = gap; best = i; }
        }
        return best;
    }

    private void recompute() {
        state.clear();
        state.mods = latched;
        if (padPressed) state.buttons |= PadState.EXTRA;
        for (int i = 0; i < MAX; i++) if (held[i] != null) apply(held[i], px[i], py[i]);
        if (fingers != shownFingers) { shownFingers = fingers; invalidate(); }
        if (state.same(before)) return;
        boolean redraw = !state.sameController(before) || !state.sameKeys(before);
        if (haptics && (state.buttons & ~before.buttons) != 0)
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        before.set(state);
        listener.onPad(state);
        if (redraw) invalidate();
    }

    private void apply(PadLayout.Item item, float x, float y) {
        float dx = (x - item.x) / item.hw, dy = (item.y - y) / item.hh;
        float far = (float) Math.hypot(dx, dy);
        switch (item.kind) {
            case PadLayout.KEY:
                if (modifier(item) != 0) state.mods |= modifier(item); else state.addKey(item.mask);
                break;
            case PadLayout.TOGGLE:
                break;
            case PadLayout.TOUCHPAD:
                break;   // handled as a gesture
            case PadLayout.FACE:
                // The thumb can slide between face buttons, or cover two at once.
                for (PadLayout.Item f : layout.items)
                    if (f.kind == PadLayout.FACE && f.hit(x, y, 1.8f * layout.unit)) state.buttons |= f.mask;
                break;
            case PadLayout.DPAD:
                if (far < 0.22f) break;
                double turn = Math.toDegrees(Math.atan2(dy, dx));
                if (Math.abs(turn) < 67.5) state.buttons |= PadState.RIGHT;
                if (Math.abs(turn) > 112.5) state.buttons |= PadState.LEFT;
                if (turn > 22.5 && turn < 157.5) state.buttons |= PadState.UP;
                if (turn < -22.5 && turn > -157.5) state.buttons |= PadState.DOWN;
                break;
            case PadLayout.STICK_L:
            case PadLayout.STICK_R:
                float k = 32767 / Math.max(1, far);
                int sx = Math.round(dx * k), sy = Math.round(dy * k);
                if (item.kind == PadLayout.STICK_L) { state.lx = sx; state.ly = sy; }
                else { state.rx = sx; state.ry = sy; }
                break;
            case PadLayout.TRIGGER_L:
            case PadLayout.TRIGGER_R:
                // Analog: the lower the finger, the harder the pull.
                int pull = !analogTriggers ? 255
                        : Math.max(20, Math.min(255, Math.round((0.8f - dy) / 1.4f * 255)));
                if (item.kind == PadLayout.TRIGGER_L) state.lt = Math.max(state.lt, pull);
                else state.rt = Math.max(state.rt, pull);
                if (pull > 60) state.buttons |= item.mask;
                break;
            default:
                state.buttons |= item.mask;
        }
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(BG);
        if (layout == null) return;
        for (PadLayout.Item i : layout.items) {
            if (i.kind == PadLayout.DPAD) drawDpad(c, i);
            else if (i.kind == PadLayout.STICK_L) drawStick(c, i, state.lx, state.ly);
            else if (i.kind == PadLayout.STICK_R) drawStick(c, i, state.rx, state.ry);
            else if (i.kind == PadLayout.KEY) drawKey(c, i);
            else drawButton(c, i);
        }
        drawStatus(c);
    }

    /** One line when it fits; longer messages wrap so they stay readable. */
    private void drawStatus(Canvas c) {
        float max = layout.statusMaxWidth;
        text(status, 5 * layout.unit, statusColor);
        if (paint.measureText(status) <= max) {
            drawCentred(c, status, layout.statusX, layout.statusY);
            return;
        }
        paint.setTextSize(4 * layout.unit);
        float y = layout.statusY - 3.5f * layout.unit;
        String row = "";
        for (String word : status.split(" ")) {
            String longer = row.isEmpty() ? word : row + " " + word;
            if (!row.isEmpty() && paint.measureText(longer) > max) {
                drawCentred(c, row, layout.statusX, y);
                y += 5.2f * layout.unit;
                row = word;
            } else row = longer;
        }
        drawCentred(c, row, layout.statusX, y);
    }

    private void drawStick(Canvas c, PadLayout.Item i, int x, int y) {
        fill(FILL); c.drawCircle(i.x, i.y, i.hw, paint);
        boolean moved = x != 0 || y != 0;
        line(moved ? PRESSED : EDGE, 0.7f); c.drawCircle(i.x, i.y, i.hw, paint);
        float reach = i.hw * 0.48f, kx = i.x + reach * x / 32767f, ky = i.y - reach * y / 32767f;
        fill(moved ? PRESSED : EDGE); c.drawCircle(kx, ky, i.hw * 0.52f, paint);
    }

    private void drawDpad(Canvas c, PadLayout.Item i) {
        float r = i.hw, t = r * 0.36f, corner = r * 0.12f;
        fill(FILL);
        rect.set(i.x - r, i.y - t, i.x + r, i.y + t); c.drawRoundRect(rect, corner, corner, paint);
        rect.set(i.x - t, i.y - r, i.x + t, i.y + r); c.drawRoundRect(rect, corner, corner, paint);
        arrow(c, i, 0, -1, PadState.UP); arrow(c, i, 0, 1, PadState.DOWN);
        arrow(c, i, -1, 0, PadState.LEFT); arrow(c, i, 1, 0, PadState.RIGHT);
    }

    private void arrow(Canvas c, PadLayout.Item i, int ax, int ay, int mask) {
        boolean on = (state.buttons & mask) != 0;
        float r = i.hw, t = r * 0.36f, s = r * 0.17f, x = i.x + ax * r * 0.67f, y = i.y + ay * r * 0.67f;
        if (on) {
            fill(PRESSED);
            float hx = ax == 0 ? t : r * 0.32f, hy = ay == 0 ? t : r * 0.32f;
            float mx = i.x + ax * r * 0.68f, my = i.y + ay * r * 0.68f;
            rect.set(mx - hx, my - hy, mx + hx, my + hy);
            c.drawRoundRect(rect, r * 0.12f, r * 0.12f, paint);
        }
        fill(on ? PRESSED_INK : INK);
        path.reset();
        path.moveTo(x + ax * s, y + ay * s);
        path.lineTo(x - ax * s + ay * s, y - ay * s + ax * s);
        path.lineTo(x - ax * s - ay * s, y - ay * s - ax * s);
        path.close();
        c.drawPath(path, paint);
    }

    private void drawKey(Canvas c, PadLayout.Item i) {
        int mod = modifier(i);
        boolean on = mod != 0 && (state.mods & mod) != 0;
        for (int k = 0; mod == 0 && k < 48; k += 8) on |= (state.keys >> k & 255) == i.mask;
        fill(on ? PRESSED : FILL);
        float corner = Math.min(i.hw, i.hh) * 0.25f;
        rect.set(i.x - i.hw, i.y - i.hh, i.x + i.hw, i.y + i.hh);
        c.drawRoundRect(rect, corner, corner, paint);
        line(on ? PRESSED : EDGE, 0.35f);
        c.drawRoundRect(rect, corner, corner, paint);
        int ink = on ? PRESSED_INK : INK;
        float s = Math.min(i.hw, i.hh) * 0.35f;
        fill(ink);
        switch (i.label) {
            case "up": poly(c, i.x, i.y - s, i.x + s, i.y + s, i.x - s, i.y + s); return;
            case "down": poly(c, i.x, i.y + s, i.x + s, i.y - s, i.x - s, i.y - s); return;
            case "left": poly(c, i.x - s, i.y, i.x + s, i.y - s, i.x + s, i.y + s); return;
            case "right": poly(c, i.x + s, i.y, i.x - s, i.y - s, i.x - s, i.y + s); return;
            case "": return;
        }
        if (i.label.length() == 3 && i.label.charAt(1) == ' ') {
            text(i.label.substring(0, 1), i.hh * 0.7f, ink);
            drawCentred(c, i.label.substring(0, 1), i.x, i.y - i.hh * 0.45f);
            text(i.label.substring(2), i.hh * 0.85f, ink);
            drawCentred(c, i.label.substring(2), i.x, i.y + i.hh * 0.4f);
            return;
        }
        text(i.label, i.hh * (i.label.length() == 1 ? 1f : 0.75f), ink);
        float wide = paint.measureText(i.label), room = i.hw * 1.7f;
        if (wide > room) paint.setTextSize(paint.getTextSize() * room / wide);
        drawCentred(c, i.label, i.x, i.y);
    }

    private void drawButton(Canvas c, PadLayout.Item i) {
        boolean on = i.mask != 0 && (state.buttons & i.mask) != 0;
        boolean touched = i.kind == PadLayout.TOUCHPAD && fingers > 0;
        int pull = i.kind == PadLayout.TRIGGER_L ? state.lt : i.kind == PadLayout.TRIGGER_R ? state.rt : 0;
        fill(on ? PRESSED : FILL);
        shape(c, i);
        int ink = on ? PRESSED_INK : i.kind == PadLayout.FACE ? faceColor(i.mask) : INK;
        line(on || touched || pull > 0 ? PRESSED : i.kind == PadLayout.FACE ? ink : EDGE, 0.7f);
        shape(c, i);
        icon(c, i, ink);
    }

    private void shape(Canvas c, PadLayout.Item i) {
        if (i.round) { c.drawCircle(i.x, i.y, i.hw, paint); return; }
        float corner = Math.min(i.hw, i.hh) * 0.4f;
        rect.set(i.x - i.hw, i.y - i.hh, i.x + i.hw, i.y + i.hh);
        c.drawRoundRect(rect, corner, corner, paint);
    }

    private int faceColor(int mask) {
        if (style == PadLayout.SWITCH) return INK;
        boolean ps = style == PadLayout.PLAYSTATION;
        if (mask == PadState.SOUTH) return ps ? BLUE : GREEN;
        if (mask == PadState.EAST) return RED;
        if (mask == PadState.WEST) return ps ? PINK : BLUE;
        return ps ? GREEN : YELLOW;
    }

    private void icon(Canvas c, PadLayout.Item i, int ink) {
        float s = Math.min(i.hw, i.hh) * 0.42f, x = i.x, y = i.y;
        line(ink, 1f);
        switch (i.label) {
            case "cross":
                c.drawLine(x - s, y - s, x + s, y + s, paint); c.drawLine(x - s, y + s, x + s, y - s, paint); break;
            case "circle": c.drawCircle(x, y, s * 1.1f, paint); break;
            case "square": rect.set(x - s, y - s, x + s, y + s); c.drawRoundRect(rect, 0, 0, paint); break;
            case "triangle":
                poly(c, x, y - s * 1.2f, x + s * 1.15f, y + s * 0.8f, x - s * 1.15f, y + s * 0.8f); break;
            case "plus": c.drawLine(x, y - s, x, y + s, paint); // then the bar of the minus
            case "minus": c.drawLine(x - s, y, x + s, y, paint); break;
            case "menu":
                for (int k = -1; k <= 1; k++) c.drawLine(x - s, y + k * s * 0.75f, x + s, y + k * s * 0.75f, paint);
                break;
            case "view":
                rect.set(x - s, y - s, x + s * 0.35f, y + s * 0.35f); c.drawRoundRect(rect, 0, 0, paint);
                rect.set(x - s * 0.35f, y - s * 0.35f, x + s, y + s); c.drawRoundRect(rect, 0, 0, paint); break;
            case "share":
                c.drawLine(x, y - s, x, y + s * 0.3f, paint);
                c.drawLine(x, y - s, x - s * 0.55f, y - s * 0.4f, paint);
                c.drawLine(x, y - s, x + s * 0.55f, y - s * 0.4f, paint);
                c.drawLine(x - s, y + s, x + s, y + s, paint); break;
            case "capture": c.drawCircle(x, y, s, paint); break;
            case "keyboard":
                rect.set(x - s * 1.3f, y - s * 0.85f, x + s * 1.3f, y + s * 0.85f);
                c.drawRoundRect(rect, s * 0.3f, s * 0.3f, paint);
                line(ink, 0.8f);
                for (int k = -1; k <= 1; k++) c.drawLine(x + k * s * 0.7f, y - s * 0.3f, x + k * s * 0.7f + 0.1f, y - s * 0.3f, paint);
                c.drawLine(x - s * 0.55f, y + s * 0.35f, x + s * 0.55f, y + s * 0.35f, paint); break;
            case "home":
                poly(c, x, y - s * 1.1f, x + s, y - s * 0.1f, x + s, y + s, x - s, y + s, x - s, y - s * 0.1f); break;
            default:
                boolean face = i.kind == PadLayout.FACE;
                text(i.label, (face ? 9 : i.round ? 5.2f : 6.5f) * layout.unit, ink);
                float wide = paint.measureText(i.label), room = i.hw * 1.6f;
                if (wide > room) paint.setTextSize(paint.getTextSize() * room / wide);
                drawCentred(c, i.label, x, y);
        }
    }

    private void poly(Canvas c, float... p) {
        path.reset();
        path.moveTo(p[0], p[1]);
        for (int k = 2; k < p.length; k += 2) path.lineTo(p[k], p[k + 1]);
        path.close();
        c.drawPath(path, paint);
    }

    private void fill(int color) { paint.setStyle(Paint.Style.FILL); paint.setColor(color); }

    private void line(int color, float width) {
        paint.setStyle(Paint.Style.STROKE); paint.setColor(color);
        paint.setStrokeWidth(width * layout.unit);
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
    }

    private void text(String t, float size, int color) {
        fill(color); paint.setTextSize(size);
        paint.setTypeface(Typeface.DEFAULT_BOLD); paint.setTextAlign(Paint.Align.CENTER);
    }

    private void drawCentred(Canvas c, String t, float x, float y) {
        c.drawText(t, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }
}

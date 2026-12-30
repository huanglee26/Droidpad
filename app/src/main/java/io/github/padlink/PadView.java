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
    private final PadState state = new PadState(), before = new PadState(), outside = new PadState();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final int style;
    private int game, view = PadLayout.TO_PAD, viewWidth, viewHeight;
    private final boolean analogTriggers, haptics;
    private final Listener listener;
    private PadLayout layout, padLayout, keyLayout, touchLayout, menuLayout;
    // Moving and resizing controls
    private LayoutStore store;
    private LayoutEdits edits = new LayoutEdits();
    private String selected = "";
    private boolean dragged, resetAsked, changed;
    private int dragFinger = -1;
    private float grabX, grabY, downX, downY;
    private Runnable onEdited, onGame, onKeys;
    private KeyBinds binds;   // set while buttons act as keyboard keys
    /** Modifiers tapped once stay down for the next key, as on the Windows on-screen keyboard. */
    private int latched, modsUsed;
    private final boolean mouse, gestures;

    // Touchpad gesture in progress
    private int fingers, mostFingers, shownFingers;
    private boolean travelled, dragging, padPressed;
    private float travel, restX, restY, restWheel;
    // What a multi-finger touch turned out to be; it can't change until the fingers lift.
    private static final int UNDECIDED = 0, SCROLL = 1, PAN = 2, ZOOM = 3, DONE = 4;
    private int gesture, chordMods, chordKey, tapClick;
    private float sumX, sumY, sumSpread, tilt, aimX, aimY;
    private boolean aimOnly;
    private Runnable onHide;
    private long touchedAt, tappedAt = -1000;
    private final Runnable endClick = () -> { tapClick = 0; recompute(); };
    private final Runnable startDrag = () -> { dragging = true; recompute(); };
    private final Runnable endChord = () -> { chordMods = chordKey = 0; recompute(); };
    private final Runnable pressPad = () -> { padPressed = true; recompute(); };

    // Floating sticks of the Mobile layout: where each finger's stick is centred now
    private final float[] baseX = new float[MAX], baseY = new float[MAX];
    private boolean swipe;
    // Rhythm: a lane that is let go for a moment, because another finger tapped it while the first was still down
    private static final int GAP = 16;   // ms, one frame, or games miss it
    private int lanes = 4, gaps;
    private final Runnable[] endGap = new Runnable[PadLayout.LANES.length];
    // Swiping to aim: finger speed becomes a push of the right stick
    private static final int LOOK_TICK = 16;
    private float swipeX, swipeY, speedX, speedY, lookX, lookY;
    private boolean looking;
    // No-look: which wedge each finger is in, and how far the user's thumb tends to land from where the zone is drawn
    private static final int HOLD = 500, DOUBLE = 280;
    private final int[] wedge = new int[MAX];
    private final float[] driftX = new float[2], driftY = new float[2];
    private int holdFinger = -1, clicking;
    private boolean heldLong;
    private final long[] tappedAreaAt = {-1000, -1000};
    private long areaDownAt;
    private final Runnable holding = this::heldLongEnough;
    private long lookedAt;
    private final Runnable lookTick = this::look;

    private String status = "";
    private int statusColor = INK;

    PadView(Context c, int style, int game, boolean analogTriggers, boolean haptics, boolean mouse, boolean gestures, Listener listener) {
        super(c);
        this.style = style; this.analogTriggers = analogTriggers;
        this.mouse = mouse; this.gestures = gestures; this.game = game;
        this.haptics = haptics; this.listener = listener;
        for (int i = 0; i < endGap.length; i++) {
            int lane = PadLayout.LANES[i];
            endGap[i] = () -> { gaps &= ~lane; recompute(); };
        }
    }

    /** Where moved controls are kept. Each number of lanes has its own places. */
    private int slot() { return game == PadLayout.RHYTHM ? 100 + lanes : game; }

    void setStatus(Link.Status s, String text) {
        status = text;
        statusColor = s == Link.Status.CONNECTED ? GREEN : s == Link.Status.ERROR ? RED : YELLOW;
        invalidate();
    }

    void releaseAll() {
        for (int i = 0; i < MAX; i++) held[i] = null;
        resetTouchpad();
        latched = 0;
        saveEdits();
        dragFinger = -1; selected = ""; resetAsked = false;
        recompute();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        viewWidth = w; viewHeight = h;
        reload();
    }

    /** Builds everything again, with any changes the user saved. */
    void reload() {
        int w = viewWidth, h = viewHeight;
        if (w == 0) return;
        saveEdits();
        if (store != null) { lanes = store.lanes(); swipe = store.swipe(); edits = store.load(style, slot()); }
        padLayout = new PadLayout(style, game, w, h, mouse, lanes);
        if (onHide != null) padLayout.addHideButton();
        keyLayout = new PadLayout(PadLayout.KEYBOARD, 0, w, h, mouse);
        touchLayout = new PadLayout(PadLayout.TOUCH, 0, w, h, mouse);
        padLayout.apply(edits);
        menuLayout = new PadLayout(PadLayout.MENU, game, w, h, mouse, lanes);
        layout = layoutFor(view);
        releaseAll();
        invalidate();
    }

    private PadLayout layoutFor(int view) {
        return view == PadLayout.TO_KEYBOARD ? keyLayout : view == PadLayout.TO_TOUCH ? touchLayout
                : view == PadLayout.TO_MENU ? menuLayout : padLayout;
    }

    boolean controllerShown() { return view == PadLayout.TO_PAD; }

    void setStore(LayoutStore s) { store = s; }

    /** Only for moving controls; runs when the user is done. */
    void editOnly(Runnable done) { onEdited = done; view = PadLayout.TO_EDIT; }

    /** Runs after the user picks another game type. */
    void setOnGame(Runnable changed) { onGame = changed; }

    /** Runs when the user turns keyboard keys on or off. */
    void setOnKeys(Runnable toggle) { onKeys = toggle; }

    /** Shows what each button sends. null means it is a normal controller. */
    void setBinds(KeyBinds b) {
        binds = b;
        invalidate();
    }

    private void setGame(int g) {
        tilt = 0;
        game = g;
        view = PadLayout.TO_PAD;
        if (store != null) store.picked(g);
        reload();
        if (onGame != null) onGame.run();
    }

    void show(int view) {
        releaseAll();
        if (view == PadLayout.TO_HIDE) { if (onHide != null) onHide.run(); return; }
        if (view == PadLayout.TO_KEYS) {
            if (onKeys != null) onKeys.run();
            view = PadLayout.TO_PAD;
        }
        if (view == PadLayout.TO_SWIPE) {
            swipe = !swipe;
            if (store != null) store.swipe(swipe);
            view = PadLayout.TO_PAD;
        }
        if (view == PadLayout.TO_LANES) {   // stays on the menu, to tap through them
            lanes = lanes == 6 ? 2 : lanes + 2;
            if (store != null) store.lanes(lanes);
            reload();
            return;
        }
        this.view = view;
        layout = layoutFor(view);
        invalidate();
    }

    /** Gyro aiming on the right stick, added to whatever the thumb does. */
    void setAim(float x, float y) {
        if (x == aimX && y == aimY) return;
        aimX = x; aimY = y;
        recompute();
    }

    void setAimOnly(boolean on) { aimOnly = on; }

    /** Gyro aiming with the mouse. Right and down are positive. */
    void moveMouse(float dx, float dy) {
        if (aimOnly && state.lt <= 60) return;
        restX += dx; restY += dy;
        int x = (int) restX, y = (int) restY;
        if (x == 0 && y == 0) return;
        restX -= x; restY -= y; state.mx += x; state.my += y;
        recompute();
    }

    /** See-through controls to draw over a game, with a button to hide them. */
    void setOverlay(Runnable hide) { onHide = hide; }

    /** Input from a real controller; it works together with the touch controls. */
    void setController(PadState s) {
        outside.set(s);
        recompute();
    }

    /** Steering from -1 (left) to 1 (right), used while the steering stick isn't touched. */
    void setTilt(float steer) {
        if (Math.abs(steer - tilt) < 0.004f) return;
        tilt = steer;
        recompute();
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
        if (view == PadLayout.TO_EDIT) { edit(e); return true; }
        int index = e.getActionIndex(), id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (id < MAX) {
                    px[id] = e.getX(index); py[id] = e.getY(index);
                    held[id] = pick(px[id], py[id]);
                    baseX[id] = px[id]; baseY[id] = py[id];
                    if (held[id] != null && held[id].area()) {
                        for (int i = 0; i < MAX; i++) if (i != id && held[i] == held[id]) held[id] = null;   // one thumb per stick
                        if (held[id] != null && game == PadLayout.NO_LOOK) areaDown(held[id]);
                        invalidate();
                    }
                    if (isZone(held[id])) zoneDown(id);
                    if (isLane(held[id])) laneDown(id);
                    if ((game == PadLayout.NO_LOOK || game == PadLayout.RHYTHM) && view == PadLayout.TO_PAD && held[id] != null
                            && (held[id].kind == PadLayout.TOGGLE || held[id].mask == PadState.HOME)) {
                        // Easy to touch by accident without looking, so these need a longer press.
                        removeCallbacks(holding);
                        holdFinger = id; heldLong = false;
                        postDelayed(holding, HOLD);
                        break;
                    }
                    if (isPad(id)) padDown();
                    else if (held[id] != null && held[id].kind == PadLayout.KEY) keyDown(held[id]);
                    else if (held[id] != null && held[id].kind == PadLayout.TOGGLE) { show(held[id].mask); return true; }
                    else if (held[id] != null && held[id].kind == PadLayout.GAME) { setGame(held[id].mask); return true; }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                float moveX = 0, moveY = 0, before = spread();
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int p = e.getPointerId(i);
                    if (p < MAX && isPad(p)) { moveX += e.getX(i) - px[p]; moveY += e.getY(i) - py[p]; }
                    if (p < MAX) floating(p, e.getX(i), e.getY(i));
                    if (p < MAX && isLane(held[p])) held[p] = laneAt(p);
                }
                if (fingers > 0) padMove(moveX / fingers / layout.unit, moveY / fingers / layout.unit,
                        (spread() - before) / layout.unit);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id < MAX) {
                    boolean wasPad = isPad(id);
                    if (held[id] != null && held[id].kind == PadLayout.KEY) keyUp(held[id]);
                    if (held[id] != null && held[id].area()) { areaUp(id); invalidate(); }
                    if (id == holdFinger) { removeCallbacks(holding); holdFinger = -1; heldLong = false; }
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

    // ---- lanes ----

    private static boolean isLane(PadLayout.Item i) { return i != null && i.kind == PadLayout.LANE; }

    /** Two fingers taking turns on one lane overlap a little. Without a gap the game would see one long press. */
    private void laneDown(int id) {
        for (int i = 0; i < MAX; i++) if (i != id && held[i] == held[id]) {
            int mask = held[id].mask;
            if ((gaps & mask) != 0) return;
            gaps |= mask;
            for (int k = 0; k < endGap.length; k++) if (PadLayout.LANES[k] == mask) postDelayed(endGap[k], GAP);
            return;
        }
    }

    /** The lane a sliding finger is over. Its own lane reaches a little further, so a border doesn't flicker. */
    private PadLayout.Item laneAt(int id) {
        PadLayout.Item best = held[id];
        float near = Math.abs(px[id] - best.x) / best.hw * 0.9f;
        if (near < 1) return best;
        for (PadLayout.Item i : layout.items) if (isLane(i)) {
            float far = Math.abs(px[id] - i.x) / i.hw;
            if (far < near) { near = far; best = i; }
        }
        return best;
    }

    private void drawLane(Canvas c, PadLayout.Item i) {
        boolean on = (state.buttons & i.mask) != 0;
        fill(on ? PRESSED : FILL); shape(c, i);
        line(on ? PRESSED : EDGE, 0.7f); shape(c, i);
        String says = binds == null ? i.label : KeyBinds.nameOf(binds.get(i.mask));
        boolean inner = i.mask == PadState.UP || i.mask == PadState.NORTH;
        text(says, 12 * layout.unit * i.scale, on ? PRESSED_INK : inner ? BLUE : INK);
        fit(says, i.hw * 1.6f);
        drawCentred(c, says, i.x, i.y);
    }

    // ---- floating sticks ----

    /** The fire button of the Mobile layout aims too, once the thumb slides away from where it pressed. */
    private boolean aims(int id) {
        return held[id] != null && (held[id].kind == PadLayout.AREA_R || firing(id) || clicks(id, PadState.R3));
    }

    private boolean firing(int id) { return held[id] != null && game == PadLayout.MOBILE && held[id].kind == PadLayout.TRIGGER_R; }

    /** The stick clicks of the No-look layout steer too: press, then slide. */
    private boolean clicks(int id, int stick) {
        return held[id] != null && game == PadLayout.NO_LOOK && held[id].kind == PadLayout.BUTTON && held[id].mask == stick;
    }

    private boolean steers(int id) { return held[id] != null && (held[id].kind == PadLayout.AREA_L || clicks(id, PadState.L3)); }

    /** A finger is now at x, y. The stick comes along when the thumb goes past its edge, so turning back works at once. */
    private void floating(int id, float x, float y) {
        float dx = x - px[id], dy = y - py[id];
        px[id] = x; py[id] = y;
        if (!steers(id) && !aims(id)) return;
        if (swipe && aims(id)) { swiped(dx / layout.unit, dy / layout.unit); return; }
        float reach = PadLayout.FLOAT_REACH * layout.unit, ax = x - baseX[id], ay = y - baseY[id], far = (float) Math.hypot(ax, ay);
        if (far > reach) { baseX[id] = x - ax / far * reach; baseY[id] = y - ay / far * reach; }
        invalidate();
    }

    /** Right and up from -1 to 1, or null at rest. */
    private float[] push(int id) {
        float reach = PadLayout.FLOAT_REACH * layout.unit;
        float x = (px[id] - baseX[id]) / reach, y = (baseY[id] - py[id]) / reach, far = (float) Math.hypot(x, y);
        // Holding a button always wobbles a little; that shouldn't move the aim.
        float still = !held[id].area() ? 0.3f : 0.08f;
        if (far <= still) return null;
        float k = Math.min(1, (far - still) / (1 - still)) / far;
        return new float[]{x * k, y * k};
    }

    /** Distances in layout units, right and down. */
    private void swiped(float dx, float dy) {
        if (binds != null && binds.right == KeyBinds.MOUSE) {   // a real mouse follows the thumb exactly
            float gain = new float[]{8, 14, 24}[binds.speed];
            restX += dx * gain; restY += dy * gain;
            int x = (int) restX, y = (int) restY;
            restX -= x; restY -= y; state.mx += x; state.my += y;
            return;
        }
        swipeX += dx; swipeY += dy;
        if (looking) return;
        looking = true;
        lookedAt = SystemClock.elapsedRealtime();
        postDelayed(lookTick, LOOK_TICK);
    }

    private void look() {
        long now = SystemClock.elapsedRealtime();
        float seconds = Math.max(1, now - lookedAt) / 1000f;
        lookedAt = now;
        speedX += (swipeX / seconds - speedX) * 0.55f;
        speedY += (swipeY / seconds - speedY) * 0.55f;
        swipeX = swipeY = 0;
        float speed = (float) Math.hypot(speedX, speedY);
        if (speed < 3) stopLooking();
        else {
            // Games ignore small pushes, so start above that. Full push at a quick flick.
            float amount = Math.min(1, 0.22f + 0.78f * speed / 170);
            lookX = speedX / speed * amount; lookY = -speedY / speed * amount;
            postDelayed(lookTick, LOOK_TICK);
        }
        recompute();
    }

    private void stopLooking() {
        removeCallbacks(lookTick);
        looking = false;
        swipeX = swipeY = speedX = speedY = lookX = lookY = 0;
    }

    private void drawFloating(Canvas c, PadLayout.Item area) {
        boolean right = area.kind == PadLayout.AREA_R;
        int finger = -1;
        for (int i = 0; i < MAX; i++) if (held[i] == area) finger = i;
        float reach = PadLayout.FLOAT_REACH * layout.unit;
        if (finger < 0) {   // only a hint; the thumb can land anywhere
            float x = layout.restX(area), y = layout.restY(area);
            if (!minimal()) { line(EDGE, 0.5f); c.drawCircle(x, y, reach, paint); }
            String says = right ? swipe ? "Swipe" : "Aim" : "Move";
            text(says, 5 * layout.unit, EDGE);
            drawCentred(c, says, x, y);
            return;
        }
        if (right && swipe) {
            line(PRESSED, 0.7f); c.drawCircle(px[finger], py[finger], reach * 0.6f, paint);
            return;
        }
        float x = baseX[finger], y = baseY[finger], dx = px[finger] - x, dy = py[finger] - y;
        float in = Math.min(1, reach / Math.max(1, (float) Math.hypot(dx, dy)));
        if (!minimal()) { fill(FILL); c.drawCircle(x, y, reach, paint); }
        line(PRESSED, 0.7f); c.drawCircle(x, y, reach, paint);
        fill(PRESSED); c.drawCircle(x + dx * in, y + dy * in, reach * 0.45f, paint);
    }

    // ---- playing without looking ----

    private static boolean isZone(PadLayout.Item i) {
        return i != null && (i.kind == PadLayout.ZONE_FACE || i.kind == PadLayout.ZONE_DPAD);
    }

    private static int side(PadLayout.Item i) { return i.kind == PadLayout.ZONE_FACE || i.kind == PadLayout.AREA_R ? 1 : 0; }

    private void heldLongEnough() {
        PadLayout.Item i = holdFinger < 0 ? null : held[holdFinger];
        heldLong = true;
        if (i != null && i.kind == PadLayout.TOGGLE) {
            if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            show(i.mask);
        } else recompute();
    }

    /** Which wedge a touch is in: 0 to 3, clockwise from the top. now is the one the finger is in already, or -1. */
    private int wedgeAt(PadLayout.Item zone, float x, float y, int now) {
        int s = side(zone);
        float dx = (x - zone.x) / zone.hw - driftX[s], dy = (y - zone.y) / zone.hh - driftY[s];
        // A thumb resting on a border shouldn't flicker between two buttons.
        float across = Math.abs(dx) * (now == 1 || now == 3 ? 1.3f : 1), along = Math.abs(dy) * (now == 0 || now == 2 ? 1.3f : 1);
        return across > along ? dx > 0 ? 1 : 3 : dy > 0 ? 2 : 0;
    }

    /** Slowly shifts the zone's middle to suit where this thumb really lands. */
    private void zoneDown(int id) {
        PadLayout.Item zone = held[id];
        int s = side(zone), w = wedge[id] = wedgeAt(zone, px[id], py[id], -1);
        float aimX = w == 1 ? 0.55f : w == 3 ? -0.55f : 0, aimY = w == 2 ? 0.55f : w == 0 ? -0.55f : 0;
        float offX = (px[id] - zone.x) / zone.hw - driftX[s] - aimX, offY = (py[id] - zone.y) / zone.hh - driftY[s] - aimY;
        driftX[s] = Math.max(-0.25f, Math.min(0.25f, driftX[s] + offX * 0.08f));
        driftY[s] = Math.max(-0.25f, Math.min(0.25f, driftY[s] + offY * 0.08f));
    }

    /** Tapping a stick and touching it again clicks it, for as long as that second touch lasts. */
    private void areaDown(PadLayout.Item area) {
        long now = SystemClock.elapsedRealtime();
        areaDownAt = now;
        if (now - tappedAreaAt[side(area)] < DOUBLE) clicking |= side(area) == 0 ? PadState.L3 : PadState.R3;
        tappedAreaAt[side(area)] = -1000;
    }

    private void areaUp(int id) {
        int s = side(held[id]), click = s == 0 ? PadState.L3 : PadState.R3;
        long now = SystemClock.elapsedRealtime();
        boolean moved = Math.hypot(px[id] - baseX[id], py[id] - baseY[id]) > 3 * layout.unit;
        if ((clicking & click) == 0 && !moved && now - areaDownAt < 200) tappedAreaAt[s] = now;
        clicking &= ~click;
    }

    private void drawZone(Canvas c, PadLayout.Item i) {
        boolean face = i.kind == PadLayout.ZONE_FACE;
        int s = side(i);
        int[] masks = face ? PadLayout.FACES : PadLayout.ARROWS;
        float x = i.x + driftX[s] * i.hw, y = i.y + driftY[s] * i.hh;
        boolean plain = minimal();
        if (!plain) {
            fill(FILL); shape(c, i);
            line(EDGE, 0.7f); shape(c, i);
        }
        float in = Math.min(i.hw, i.hh) * 0.12f;   // stay inside the rounded corners
        float l = i.x - i.hw + in, r = i.x + i.hw - in, t = i.y - i.hh + in, b = i.y + i.hh - in;
        float[][] corners = {{l, t, r, t}, {r, t, r, b}, {r, b, l, b}, {l, b, l, t}};
        for (int k = 0; k < 4 && !plain; k++) if ((state.buttons & masks[k]) != 0) {
            fill(PRESSED);
            poly(c, x, y, corners[k][0], corners[k][1], corners[k][2], corners[k][3]);
        }
        line(EDGE, plain ? 0.4f : 0.7f);
        for (float[] at : corners) c.drawLine(x, y, at[0], at[1], paint);
        for (int k = 0; k < 4; k++) {
            boolean on = (state.buttons & masks[k]) != 0;
            float lx = x + (k == 1 ? 0.62f : k == 3 ? -0.62f : 0) * i.hw, ly = y + (k == 2 ? 0.62f : k == 0 ? -0.62f : 0) * i.hh;
            int ink = on ? plain ? PRESSED : PRESSED_INK : face ? faceColor(masks[k]) : INK;
            float size = 7 * layout.unit * i.scale;
            if (face || binds != null) {
                icon(c, new PadLayout.Item(PadLayout.FACE, masks[k], lx, ly, size, size, true, face ? layout.faceLabel(k) : "", i.scale), ink);
                continue;
            }
            float a = size * 0.45f;
            fill(ink);
            if (k == 0) poly(c, lx, ly - a, lx + a, ly + a, lx - a, ly + a);
            else if (k == 1) poly(c, lx + a, ly, lx - a, ly - a, lx - a, ly + a);
            else if (k == 2) poly(c, lx, ly + a, lx + a, ly - a, lx - a, ly - a);
            else poly(c, lx - a, ly, lx + a, ly - a, lx + a, ly + a);
        }
    }

    // ---- moving and resizing controls ----

    private void edit(MotionEvent e) {
        int index = e.getActionIndex(), id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float x = e.getX(index), y = e.getY(index);
                for (PadLayout.Item t : layout.tools) if (t.hit(x, y, layout.unit * 0.6f)) { tool(t.mask); return; }
                resetAsked = false;
                PadLayout.Item i = pick(x, y);
                selected = i == null ? "" : layout.id(i);
                PadLayout.Block b = selected.isEmpty() ? null : layout.block(selected);
                if (b != null) {
                    dragFinger = id; dragged = false;
                    downX = x; downY = y; grabX = b.x() - x; grabY = b.y() - y;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                for (int k = 0; k < e.getPointerCount(); k++) if (e.getPointerId(k) == dragFinger) drag(e.getX(k), e.getY(k));
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (id != dragFinger) break;   // otherwise the same as the last finger
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragFinger = -1;
                saveEdits();
        }
        invalidate();
    }

    private void drag(float x, float y) {
        // A tap that only selects shouldn't nudge anything.
        if (!dragged && Math.hypot(x - downX, y - downY) < 1.5f * layout.unit) return;
        dragged = changed = true;
        layout.move(edits, selected, x + grabX, y + grabY, edits.get(selected)[2]);
    }

    private void tool(int which) {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        boolean sure = resetAsked;
        resetAsked = false;
        if (which == PadLayout.FINISH) {
            show(PadLayout.TO_PAD);
            if (onEdited != null) onEdited.run();
        } else if (which == PadLayout.RESET) {
            if (sure) { edits.clear(); layout.apply(edits); selected = ""; changed = true; saveEdits(); }
            else resetAsked = !edits.isEmpty();
        } else if (!selected.isEmpty()) {
            PadLayout.Block b = layout.block(selected);
            changed = true;
            layout.move(edits, selected, b.x(), b.y(), edits.get(selected)[2] + (which == PadLayout.BIGGER ? 10 : -10));
            saveEdits();
        }
        invalidate();
    }

    private void saveEdits() {
        if (changed && store != null) store.save(style, slot(), edits);
        changed = false;
    }

    private void drawEditing(Canvas c) {
        for (PadLayout.Item i : layout.items) {
            if (layout.id(i).isEmpty()) continue;
            for (PadLayout.Item other : layout.items)
                if (!layout.id(other).isEmpty() && layout.covers(i, other)) { line(RED, 1f); shape(c, i); break; }
        }
        PadLayout.Block b = selected.isEmpty() ? null : layout.block(selected);
        if (b != null) {
            line(PRESSED, 0.8f);
            float room = layout.unit;
            rect.set(b.left - room, b.top - room, b.right + room, b.bottom + room);
            c.drawRoundRect(rect, 3 * room, 3 * room, paint);
        }
        for (PadLayout.Item t : layout.tools) {
            boolean needs = t.mask <= PadLayout.BIGGER && b == null;
            boolean strong = t.mask == PadLayout.FINISH || t.mask == PadLayout.RESET && resetAsked;
            fill(strong ? PRESSED : FILL); shape(c, t);
            line(strong ? PRESSED : EDGE, 0.7f); shape(c, t);
            drawLabel(c, t, t.mask == PadLayout.RESET && resetAsked ? "Sure?" : t.label, strong ? PRESSED_INK : needs ? EDGE : INK);
        }
    }

    private void drawLabel(Canvas c, PadLayout.Item i, String label, int ink) {
        text(label, 6.5f * layout.unit, ink);
        float wide = paint.measureText(label), room = i.hw * 1.6f;
        if (wide > room) paint.setTextSize(paint.getTextSize() * room / wide);
        drawCentred(c, label, i.x, i.y);
    }

    private boolean isPad(int id) { return held[id] != null && held[id].kind == PadLayout.TOUCHPAD; }

    /** Distance between the first two fingers on the touchpad. */
    private float spread() {
        int first = -1;
        for (int i = 0; i < MAX; i++) {
            if (!isPad(i)) continue;
            if (first < 0) first = i;
            else return (float) Math.hypot(px[i] - px[first], py[i] - py[first]);
        }
        return 0;
    }

    private void padDown() {
        long now = SystemClock.elapsedRealtime();
        if (++fingers > 1) {
            mostFingers = Math.max(mostFingers, fingers);
            sumX = sumY = sumSpread = 0;
            removeCallbacks(pressPad);
            return;
        }
        mostFingers = 1; travel = 0; travelled = false; touchedAt = now;
        gesture = UNDECIDED; sumX = sumY = sumSpread = 0;
        if (now - tappedAt < 250) {
            // Second touch right after a tap: hold the left button, for dragging or double-clicking.
            removeCallbacks(endClick);
            tapClick = 0;
            postDelayed(startDrag, 30);
        } else if (layout.style == PadLayout.PLAYSTATION) postDelayed(pressPad, 500);
    }

    /** Distances are in layout units, so speed feels the same on every screen. */
    private void padMove(float dx, float dy, float spread) {
        float step = (float) Math.hypot(dx, dy);
        travel += Math.max(step, Math.abs(spread) / 2);
        sumX += dx; sumY += dy; sumSpread += spread;
        if (!travelled) {
            if (travel < 1.2f * mostFingers) return;   // resting fingers wobble a little
            travelled = true;
            removeCallbacks(pressPad);
        }
        if (padPressed || fingers < mostFingers) return;
        if (fingers == 1) {
            float gain = 9 + Math.min(24, step * 11);   // slow = precise, fast = far
            restX += dx * gain; restY += dy * gain;
            int x = (int) restX, y = (int) restY;
            restX -= x; restY -= y; state.mx += x; state.my += y;
            return;
        }
        if (fingers == 2) twoFingers(dx, dy, spread);
        else if (gestures && gesture == UNDECIDED) swipe();
    }

    private void twoFingers(float dx, float dy, float spread) {
        if (gesture == UNDECIDED) {
            float across = Math.abs(sumX), along = Math.abs(sumY), apart = Math.abs(sumSpread) / 2;
            if (Math.max(apart, Math.max(across, along)) < 1.5f) return;
            gesture = gestures && apart > across && apart > along ? ZOOM : across > along * 1.5f ? PAN : SCROLL;
            restWheel = 0;
        }
        restWheel += gesture == ZOOM ? spread * 40 : gesture == PAN ? -dx * 35 : dy * 35;
        int w = (int) restWheel;
        restWheel -= w;
        if (gesture == PAN) state.pan += w; else state.wheel += w;
    }

    /** Three- and four-finger swipes, sent as the matching Windows shortcuts. */
    private void swipe() {
        float across = Math.abs(sumX), along = Math.abs(sumY);
        if (Math.max(across, along) < 6) return;
        gesture = DONE;
        final int ctrl = 1, shift = 2, alt = 4, win = 8, tab = 0x2B, d = 0x07, right = 0x4F, left = 0x50;
        if (along > across) {
            if (sumY < 0) chord(win, tab); else chord(win, d);                    // all windows / desktop
        } else if (mostFingers == 3) chord(sumX > 0 ? alt : alt | shift, tab);    // switch app
        else chord(ctrl | win, sumX < 0 ? right : left);                          // switch desktop
    }

    private void chord(int mods, int key) {
        chordMods = mods; chordKey = key;
        if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        removeCallbacks(endChord);
        postDelayed(endChord, 70);
    }

    private void padUp() {
        if (gesture == ZOOM) {   // keep Ctrl down until the last zoom step has arrived
            gesture = DONE; chordMods = 1; chordKey = 0;
            removeCallbacks(endChord);
            postDelayed(endChord, 70);
        }
        if (--fingers > 0) return;
        long now = SystemClock.elapsedRealtime();
        removeCallbacks(pressPad);
        removeCallbacks(startDrag);
        boolean tap = !travelled && !padPressed && now - touchedAt < 250;
        padPressed = false;
        if (dragging) dragging = false;
        else if (tap && mostFingers <= 3) {
            tapClick = mostFingers == 1 ? PadState.LEFT_CLICK
                    : mostFingers == 2 ? PadState.RIGHT_CLICK : PadState.MIDDLE_CLICK;
            if (mostFingers == 1) tappedAt = now;
            if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            removeCallbacks(endClick);
            postDelayed(endClick, 60);
        }
    }

    private void resetTouchpad() {
        removeCallbacks(pressPad); removeCallbacks(startDrag);
        removeCallbacks(endClick); removeCallbacks(endChord);
        fingers = tapClick = chordMods = chordKey = 0;
        gesture = UNDECIDED;
        dragging = padPressed = false; tappedAt = -1000;
        stopLooking();
        for (Runnable r : endGap) removeCallbacks(r);
        gaps = 0;
        removeCallbacks(holding);
        holdFinger = -1; heldLong = false; clicking = 0;
        tappedAreaAt[0] = tappedAreaAt[1] = -1000;
    }

    /** Exact hit first, then the nearest control within a small margin. */
    private PadLayout.Item pick(float x, float y) {
        PadLayout.Item best = null;
        float bestGap = Float.MAX_VALUE;
        // Moved controls can overlap; the one whose middle is nearest for its size wins.
        PadLayout.Item area = null;
        for (PadLayout.Item i : layout.items) {
            if (!i.hit(x, y, 0)) continue;
            if (i.area()) { area = i; continue; }   // only where there is no button
            float far = (float) Math.hypot((x - i.x) / i.hw, (y - i.y) / i.hh);
            if (far < bestGap) { bestGap = far; best = i; }
        }
        if (best != null) return best;
        for (PadLayout.Item i : layout.items) {
            if (i.area() || !i.hit(x, y, (area == null ? 3 : 1.5f) * layout.unit)) continue;
            float gap = (float) Math.hypot(x - i.x, y - i.y) - Math.min(i.hw, i.hh);
            if (isLane(i)) gap -= 1000;   // a near miss while playing must never pause the game
            if (gap < bestGap) { bestGap = gap; best = i; }
        }
        return best == null ? area : best;
    }

    private void recompute() {
        state.clear();
        state.mods = latched | chordMods | (gesture == ZOOM ? 1 : 0);
        if (chordKey != 0) state.addKey(chordKey);
        state.mouse = tapClick | (dragging ? PadState.LEFT_CLICK : 0);
        state.lx = Math.round(tilt * 32767);
        state.buttons |= outside.buttons;
        state.lt = outside.lt; state.rt = outside.rt;
        if (outside.lx != 0 || outside.ly != 0) { state.lx = outside.lx; state.ly = outside.ly; }
        state.rx = outside.rx; state.ry = outside.ry;
        if (padPressed) state.buttons |= PadState.EXTRA;
        state.buttons |= clicking;
        for (int i = 0; i < MAX; i++) if (isZone(held[i])) {
            wedge[i] = wedgeAt(held[i], px[i], py[i], wedge[i]);
            state.buttons |= (held[i].kind == PadLayout.ZONE_FACE ? PadLayout.FACES : PadLayout.ARROWS)[wedge[i]];
        }
        for (int i = 0; i < MAX; i++) if (held[i] != null) apply(held[i], px[i], py[i]);
        for (int i = 0; i < MAX; i++) {
            boolean aim = aims(i);
            if (!aim && !steers(i) || aim && swipe) continue;
            float[] to = push(i);
            if (to == null) continue;
            int x = Math.round(to[0] * 32767), y = Math.round(to[1] * 32767);
            if (aim) { state.rx = x; state.ry = y; } else { state.lx = x; state.ly = y; }
        }
        state.buttons &= ~gaps;
        if (lookX != 0 || lookY != 0) { state.rx = Math.round(lookX * 32767); state.ry = Math.round(lookY * 32767); }
        if ((aimX != 0 || aimY != 0) && (!aimOnly || state.lt > 60)) {
            float x = state.rx / 32767f + aimX, y = state.ry / 32767f + aimY, far = Math.max(1, (float) Math.hypot(x, y));
            state.rx = Math.round(x / far * 32767); state.ry = Math.round(y / far * 32767);
        }
        if (fingers != shownFingers) { shownFingers = fingers; invalidate(); }
        if (state.same(before)) return;
        boolean redraw = !state.sameController(before) || !state.sameKeys(before) || state.mouse != before.mouse;
        boolean buzz = haptics && (state.buttons & ~before.buttons & ~outside.buttons) != 0;
        before.set(state);
        listener.onPad(state);   // first, because every millisecond counts
        if (buzz) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (redraw) invalidate();
    }

    private void apply(PadLayout.Item item, float x, float y) {
        float dx = (x - item.x) / item.hw, dy = (item.y - y) / item.hh;
        float far = (float) Math.hypot(dx, dy);
        switch (item.kind) {
            case PadLayout.CLICK:
                state.mouse |= item.mask;
                break;
            case PadLayout.PEDAL_L:
            case PadLayout.PEDAL_R:
                // Upper part is full power; slide down to ease off.
                int push = Math.max(12, Math.min(255, Math.round((dy + 0.95f) / 1.25f * 255)));
                if (item.kind == PadLayout.PEDAL_L) state.lt = Math.max(state.lt, push);
                else state.rt = Math.max(state.rt, push);
                if (push > 60) state.buttons |= item.mask;
                break;
            case PadLayout.KEY:
                if (modifier(item) != 0) state.mods |= modifier(item); else state.addKey(item.mask);
                break;
            case PadLayout.TOGGLE:
                break;
            case PadLayout.TOUCHPAD:
                break;   // handled as a gesture
            case PadLayout.AREA_L:
            case PadLayout.AREA_R:
            case PadLayout.ZONE_FACE:
            case PadLayout.ZONE_DPAD:
                break;   // depends on the finger, see recompute
            case PadLayout.FACE:
                // The thumb can slide between face buttons, or cover two at once.
                for (PadLayout.Item f : layout.items)
                    if (f.kind == PadLayout.FACE && f.hit(x, y, 1.8f * layout.unit)) {
                        state.buttons |= f.mask;
                        if (f.mask == PadState.L2) state.lt = 255;
                        if (f.mask == PadState.R2) state.rt = 255;
                    }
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
                int pull = !analogTriggers || game == PadLayout.NO_LOOK
                        || game == PadLayout.MOBILE && item.kind == PadLayout.TRIGGER_R ? 255
                        : Math.max(20, Math.min(255, Math.round((0.8f - dy) / 1.4f * 255)));
                if (item.kind == PadLayout.TRIGGER_L) state.lt = Math.max(state.lt, pull);
                else state.rt = Math.max(state.rt, pull);
                if (pull > 60) state.buttons |= item.mask;
                break;
            default:
                if (item.mask == PadState.HOME && game == PadLayout.NO_LOOK && !heldLong) break;
                state.buttons |= item.mask;
        }
    }

    @Override protected void onDraw(Canvas c) {
        if (onHide == null) c.drawColor(minimal() ? 0xFF000000 : BG);
        else if (view == PadLayout.TO_MENU) c.drawColor(BG & 0xFFFFFF | 0xD0000000);
        if (layout == null) return;
        boolean editing = view == PadLayout.TO_EDIT;
        for (PadLayout.Item i : layout.items)
            if (!editing && i.area() && noFinger(i)) drawFloating(c, i);   // hints go under the buttons
        for (PadLayout.Item i : layout.items) {
            if (i.area()) continue;
            if (editing && layout.id(i).isEmpty()) continue;   // the editing buttons take this place
            if (i.kind == PadLayout.NOTE) drawLabel(c, i, i.label, INK);
            else if (i.kind == PadLayout.DPAD) drawDpad(c, i);
            else if (isZone(i)) drawZone(c, i);
            else if (isLane(i)) drawLane(c, i);
            else if (i.kind == PadLayout.STICK_L) drawStick(c, i, state.lx, state.ly);
            else if (i.kind == PadLayout.STICK_R) drawStick(c, i, state.rx, state.ry);
            else if (i.kind == PadLayout.KEY) drawKey(c, i);
            else if (i.kind == PadLayout.PEDAL_L) drawPedal(c, i, state.lt);
            else if (i.kind == PadLayout.PEDAL_R) drawPedal(c, i, state.rt);
            else drawButton(c, i);
        }
        if (minimal()) drawDividers(c);
        for (PadLayout.Item i : layout.items) if (!editing && i.area() && !noFinger(i)) drawFloating(c, i);
        if (editing) drawEditing(c); else drawStatus(c);
    }

    /** No-look shows only labels and thin lines on black. Over a game, and while moving controls, boxes are still needed. */
    private boolean minimal() { return game == PadLayout.NO_LOOK && view == PadLayout.TO_PAD && onHide == null; }

    /** One thin line wherever two buttons meet. Follows the buttons if the user moved them. */
    private void drawDividers(Canvas c) {
        float near = 3 * layout.unit;
        line(EDGE, 0.4f);
        for (PadLayout.Item a : layout.items) for (PadLayout.Item b : layout.items) {
            if (a == b || a.area() || b.area() || a.round || b.round) continue;
            float gapX = (b.x - b.hw) - (a.x + a.hw), gapY = (b.y - b.hh) - (a.y + a.hh);
            float top = Math.max(a.y - a.hh, b.y - b.hh), bottom = Math.min(a.y + a.hh, b.y + b.hh);
            float left = Math.max(a.x - a.hw, b.x - b.hw), right = Math.min(a.x + a.hw, b.x + b.hw);
            if (gapX > -near && gapX < near && b.x > a.x && bottom - top > 1.2f * Math.min(a.hh, b.hh)) {
                float x = a.x + a.hw + gapX / 2, in = (bottom - top) * 0.12f;
                c.drawLine(x, top + in, x, bottom - in, paint);
            } else if (gapY > -near && gapY < near && b.y > a.y && right - left > 1.2f * Math.min(a.hw, b.hw)) {
                float y = a.y + a.hh + gapY / 2, in = (right - left) * 0.12f;
                c.drawLine(left + in, y, right - in, y, paint);
            }
        }
        for (PadLayout.Item i : layout.items) if (i.kind == PadLayout.BUTTON && (i.mask & (PadState.L3 | PadState.R3)) != 0)
            c.drawLine(i.x - i.hw * 0.88f, i.y - i.hh, i.x + i.hw * 0.88f, i.y - i.hh, paint);   // between the stick and its click
    }

    private boolean noFinger(PadLayout.Item area) {
        for (PadLayout.Item h : held) if (h == area) return false;
        return true;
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
        if (binds != null) {
            String key = KeyBinds.nameOf(binds.get(mask));
            text(key, r * 0.3f, on ? PRESSED_INK : INK);
            fit(key, r * 0.56f);
            drawCentred(c, key, i.x + ax * r * 0.67f, i.y + ay * r * 0.67f);
            return;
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

    private void drawPedal(Canvas c, PadLayout.Item i, int push) {
        fill(FILL);
        shape(c, i);
        float corner = Math.min(i.hw, i.hh) * 0.4f;
        if (push > 0) {
            fill(PRESSED);
            float level = Math.max(2 * corner, 2 * i.hh * push / 255f);
            rect.set(i.x - i.hw, i.y + i.hh - level, i.x + i.hw, i.y + i.hh);
            c.drawRoundRect(rect, corner, corner, paint);
        }
        line(push > 0 ? PRESSED : EDGE, 0.7f);
        shape(c, i);
        // The label sits near the bottom, which fills first, so it always has contrast.
        String label = binds == null ? i.label : KeyBinds.nameOf(binds.get(i.mask));
        text(label, 8 * layout.unit * i.scale, push > 45 ? PRESSED_INK : INK);
        fit(label, i.hw * 1.7f);
        drawCentred(c, label, i.x, i.y + i.hh - 9 * layout.unit * i.scale);
    }

    private void drawButton(Canvas c, PadLayout.Item i) {
        boolean on = i.kind == PadLayout.CLICK ? (state.mouse & i.mask) != 0
                : i.kind == PadLayout.GAME ? i.mask == game
                : i.kind == PadLayout.TOGGLE && i.mask == PadLayout.TO_KEYS ? binds != null
                : i.kind == PadLayout.TOGGLE && i.mask == PadLayout.TO_SWIPE ? swipe
                : i.kind != PadLayout.TOGGLE && i.mask != 0 && (state.buttons & i.mask) != 0;
        boolean touched = i.kind == PadLayout.TOUCHPAD && fingers > 0;
        int pull = i.kind == PadLayout.TRIGGER_L ? state.lt : i.kind == PadLayout.TRIGGER_R ? state.rt : 0;
        if (minimal()) {   // a press lights up the label
            icon(c, i, on || pull > 0 ? PRESSED : INK);
            return;
        }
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
        if (style == PadLayout.SWITCH || mask > PadState.NORTH) return INK;
        boolean ps = style == PadLayout.PLAYSTATION;
        if (mask == PadState.SOUTH) return ps ? BLUE : GREEN;
        if (mask == PadState.EAST) return RED;
        if (mask == PadState.WEST) return ps ? PINK : BLUE;
        return ps ? GREEN : YELLOW;
    }

    private void icon(Canvas c, PadLayout.Item i, int ink) {
        float s = Math.min(i.hw, i.hh) * 0.42f, x = i.x, y = i.y;
        String key = "";
        if (binds != null && (i.kind == PadLayout.BUTTON || i.kind == PadLayout.FACE
                || i.kind == PadLayout.TRIGGER_L || i.kind == PadLayout.TRIGGER_R)) {
            key = KeyBinds.nameOf(binds.get(i.mask));
            if (key.isEmpty()) ink = EDGE;   // sends nothing
        }
        if (!key.isEmpty()) {
            text(key, Math.min(i.hh * 0.95f, 7 * layout.unit * i.scale), ink);
            fit(key, i.hw * 1.65f);
            drawCentred(c, key, x, y);
            return;
        }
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
            case "gear":
                for (int k = 0; k < 3; k++) {   // three sliders
                    float at = y + (k - 1) * s * 0.85f, knob = x + (k == 1 ? -s : s) * 0.4f;
                    c.drawLine(x - s, at, x + s, at, paint);
                    c.drawCircle(knob, at, s * 0.16f, paint);
                }
                break;
            case "hide":
                c.drawLine(x - s, y - s * 0.4f, x, y + s * 0.5f, paint);
                c.drawLine(x, y + s * 0.5f, x + s, y - s * 0.4f, paint); break;
            case "home":
                poly(c, x, y - s * 1.1f, x + s, y - s * 0.1f, x + s, y + s, x - s, y + s, x - s, y - s * 0.1f); break;
            default:
                boolean face = i.kind == PadLayout.FACE;
                text(i.label, (face ? 9 : i.hw > 10 * layout.unit * i.scale && i.round ? 9 : i.round ? 5.2f : 6.5f) * layout.unit * i.scale, ink);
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

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        // Dark and mostly solid, so labels stay readable over any game.
        paint.setColor(onHide != null && color == FILL ? color & 0xFFFFFF | 0xB8000000 : color);
    }

    private void line(int color, float width) {
        paint.setStyle(Paint.Style.STROKE); paint.setColor(color);
        paint.setStrokeWidth(width * layout.unit);
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
    }

    private void text(String t, float size, int color) {
        fill(color); paint.setTextSize(size);
        paint.setTypeface(Typeface.DEFAULT_BOLD); paint.setTextAlign(Paint.Align.CENTER);
    }

    /** Shrinks the text just set up until it fits. */
    private void fit(String t, float room) {
        float wide = paint.measureText(t);
        if (wide > room) paint.setTextSize(paint.getTextSize() * room / wide);
    }

    private void drawCentred(Canvas c, String t, float x, float y) {
        c.drawText(t, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }
}

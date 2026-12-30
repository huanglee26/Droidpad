package io.github.padlink;

import java.util.ArrayList;
import java.util.List;

/** Where everything sits on screen for each controller style. Plain maths, no Android classes. */
final class PadLayout {
    static final int XBOX = 0, PLAYSTATION = 1, SWITCH = 2, KEYBOARD = 3, TOUCH = 4, MENU = 5;
    static final int STANDARD = 0, SHOOTER = 1, RACING = 2, FIGHTING = 3, RETRO = 4, MOBILE = 5, NO_LOOK = 6, RHYTHM = 7, GAMES = 8;
    static final int TO_PAD = 0, TO_KEYBOARD = 1, TO_TOUCH = 2, TO_HIDE = 3, TO_MENU = 4, TO_EDIT = 5, TO_KEYS = 6, TO_SWIPE = 7, TO_LANES = 8;
    static final int BUTTON = 0, FACE = 1, STICK_L = 2, STICK_R = 3, DPAD = 4, TRIGGER_L = 5, TRIGGER_R = 6, TOUCHPAD = 7,
            TOGGLE = 8, KEY = 9, CLICK = 10, PEDAL_L = 11, PEDAL_R = 12, GAME = 13, TOOL = 14, NOTE = 15,
            ZONE_FACE = 18, ZONE_DPAD = 19,   // four large wedges without gaps, to use without looking
            LANE = 20,   // a full-height column of the Rhythm layout; fingers slide from one to the next
            AREA_L = 16, AREA_R = 17;   // floating sticks: they start wherever the thumb lands
    /** How far a thumb moves from there for full power, in layout units. */
    static final float FLOAT_REACH = 13;
    static final int SMALLER = 0, BIGGER = 1, RESET = 2, FINISH = 3;
    static final String EDIT_HELP = "Drag a control to move it. Tap one, then use \u2212 and + to resize it.";

    static final class Item {
        final int kind, mask;
        final float x, y, hw, hh;   // centre and half size
        final boolean round;
        final String label;
        final float scale;          // 1 unless the user resized it
        Item(int kind, int mask, float x, float y, float hw, float hh, boolean round, String label) {
            this(kind, mask, x, y, hw, hh, round, label, 1);
        }
        Item(int kind, int mask, float x, float y, float hw, float hh, boolean round, String label, float scale) {
            this.scale = scale;
            this.kind = kind; this.mask = mask; this.x = x; this.y = y;
            this.hw = hw; this.hh = hh; this.round = round; this.label = label;
        }
        boolean area() { return kind == AREA_L || kind == AREA_R; }
        boolean hit(float px, float py, float grow) {
            if (kind == NOTE) return false;
            float dx = Math.abs(px - x), dy = Math.abs(py - y);
            if (round) return dx * dx + dy * dy <= (hw + grow) * (hw + grow);
            return dx <= hw + grow && dy <= hh + grow;
        }
    }

    /** A control the user can move. The four face buttons in a diamond move as one. */
    static final class Block {
        final String id;
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        Block(String id) { this.id = id; }
        void add(Item i) {
            left = Math.min(left, i.x - i.hw); right = Math.max(right, i.x + i.hw);
            top = Math.min(top, i.y - i.hh); bottom = Math.max(bottom, i.y + i.hh);
        }
        float x() { return (left + right) / 2; }
        float y() { return (top + bottom) / 2; }
        float hw() { return (right - left) / 2; }
        float hh() { return (bottom - top) / 2; }
    }

    final List<Item> items = new ArrayList<>();
    /** The editing buttons, in the strip at the top that controls stay out of. */
    final List<Item> tools = new ArrayList<>();
    private final List<Item> usual = new ArrayList<>();
    private final int game, lanes;
    private final float width, height;
    final int style;
    final float unit, statusX, statusY, statusMaxWidth;
    private final float w, dy, c;
    private final boolean ps, sw, mouse;

    PadLayout(int style, int game, float width, float height, boolean mouse) { this(style, game, width, height, mouse, 4); }

    /** lanes only matters to the Rhythm layout: 2, 4 or 6. */
    PadLayout(int style, int game, float width, float height, boolean mouse, int lanes) {
        this.lanes = lanes;
        this.style = style; this.game = game; this.width = width; this.height = height;
        unit = Math.min(height / 100f, width / 178f);
        w = width / unit;
        c = w / 2;
        ps = style == PLAYSTATION;
        sw = style == SWITCH;
        this.mouse = mouse;
        if (style >= KEYBOARD) {
            dy = 0;
            statusX = width * 0.115f; statusY = 9 * unit; statusMaxWidth = width * 0.2f;
            if (style == KEYBOARD) keyboard(width, height);
            else if (style == TOUCH) touchpad(width, height);
            else menu(width, height, game);
            return;
        }
        dy = (height / unit - 100) * 0.6f;   // tall screens: keep controls near the thumbs
        statusX = (c - 6.5f) * unit; statusY = (dy + 9) * unit; statusMaxWidth = (2 * strip() - 13) * unit;
        switch (game) {
            case SHOOTER: shooter(); break;
            case RACING: racing(); break;
            case FIGHTING: fighting(); break;
            case RETRO: retro(); break;
            case MOBILE: mobile(); break;
            case NO_LOOK: noLook(); break;
            case RHYTHM: rhythm(); break;
            default: standard();
        }
        circle(TOGGLE, TO_MENU, c + strip() - 5.5f, 9, 5.5f, "gear");
        usual.addAll(items);
        String[] names = {"\u2212", "+", "Reset", "Done"};
        float gap = 1.3f, wide = (2 * strip() - 3 * gap) / 4.6f, x = c - strip();
        for (int i = 0; i < 4; i++) {
            float mine = i < 2 ? wide : wide * 1.3f;
            tools.add(new Item(TOOL, i, (x + mine / 2) * unit, (9 + dy) * unit, mine / 2 * unit, 7 * unit, false, names[i]));
            x += mine + gap;
        }
    }

    /** Half the width of the strip between the shoulder buttons, which holds the status and the menu button. */
    private float strip() { return Math.min(c - 64, 40); }

    // ---- moved and resized controls ----

    String id(Item i) {
        if (i.kind == TOGGLE && i.mask != TO_KEYBOARD || i.area()) return "";   // always reachable, so never moved
        return i.kind == FACE && game != FIGHTING && game != MOBILE && game != RHYTHM ? "face" : i.kind + "." + i.mask;
    }

    private static Block find(List<Item> in, String id, PadLayout l) {
        Block b = new Block(id);
        for (Item i : in) if (l.id(i).equals(id)) b.add(i);
        return b.left > b.right ? null : b;
    }

    Block block(String id) { return find(items, id, this); }
    Block usualBlock(String id) { return find(usual, id, this); }

    /** Puts every control where the user wants it, but always on screen and clear of the top strip. */
    void apply(LayoutEdits edits) {
        items.clear();
        for (Item i : usual) {
            String id = id(i);
            if (!edits.has(id)) { items.add(i); continue; }
            Block b = usualBlock(id);
            float[] at = place(b, edits.get(id));
            float s = at[2];
            items.add(new Item(i.kind, i.mask, at[0] + (i.x - b.x()) * s, at[1] + (i.y - b.y()) * s,
                    i.hw * s, i.hh * s, i.round, i.label, s));
        }
    }

    /** Centre and size of a moved control. */
    private float[] place(Block b, int[] edit) {
        float s = Math.min(edit[2] / 100f, Math.max(1, 40 * unit / Math.max(b.hw(), b.hh()))), hw = b.hw() * s, hh = b.hh() * s;
        float x = Math.max(hw, Math.min(width - hw, b.x() + edit[0] * unit / 10));
        float y = Math.max(hh, Math.min(height - hh, b.y() + edit[1] * unit / 10));
        float top = (dy + 1) * unit, bottom = (dy + 17) * unit;
        if (Math.abs(x - width / 2) < hw + strip() * unit && y + hh > top && y - hh < bottom) y = bottom + hh;
        return new float[]{x, y, s};
    }

    /** Remembers where a control really ended up, so dragging past an edge doesn't build up. */
    void move(LayoutEdits edits, String id, float x, float y, int size) {
        Block b = usualBlock(id);
        if (b == null) return;
        int[] want = {Math.round((x - b.x()) / unit * 10), Math.round((y - b.y()) / unit * 10), size};
        float[] at = place(b, want);
        edits.put(id, Math.round((at[0] - b.x()) / unit * 10), Math.round((at[1] - b.y()) / unit * 10),
                Math.min(size, Math.round(at[2] * 100)));
        apply(edits);
    }

    boolean covers(Item a, Item b) {
        if (a == b || id(a).equals(id(b))) return false;
        if (a.round && b.round) return Math.hypot(a.x - b.x, a.y - b.y) < a.hw + b.hw;
        return Math.abs(a.x - b.x) < a.hw + b.hw && Math.abs(a.y - b.y) < a.hh + b.hh;
    }

    // Every layout below is at least 178 units wide and 100 tall, and grows sideways on longer screens.

    private void standard() {
        shoulders();
        // Outer-upper and inner-lower spots; PlayStation swaps the left pair.
        float ox = 30, oy = 46, ix = 60, iy = 79;
        circle(STICK_L, 0, ps ? ix : ox, ps ? iy : oy, 16, "");
        circle(DPAD, 0, ps ? ox : ix, ps ? oy : iy, 15, "");
        circle(STICK_R, 0, w - ix, iy, 16, "");
        circle(BUTTON, PadState.L3, 20, 83, 7, ps ? "L3" : "LS");
        circle(BUTTON, PadState.R3, w - 20, 83, 7, ps ? "R3" : "RS");
        face(w - ox, oy, 13, 7.8f);
        if (ps) {
            float half = Math.min(17 + (w - 178) / 4, 26);
            rect(mouse ? TOUCHPAD : BUTTON, PadState.EXTRA, c, 43, half, 14, "PAD");
            circle(BUTTON, PadState.SELECT, c - half - 10, 34, 6, "share");
            circle(BUTTON, PadState.START, c + half + 10, 34, 6, "menu");
            circle(BUTTON, PadState.HOME, mouse ? c - 8 : c, mouse ? 65 : 66, mouse ? 6 : 7, "home");
            if (mouse) circle(TOGGLE, TO_KEYBOARD, c + 8, 65, 6, "keyboard");
        } else {
            circle(BUTTON, PadState.SELECT, c - 17, 37, 6, sw ? "minus" : "view");
            circle(BUTTON, PadState.START, c + 17, 37, 6, sw ? "plus" : "menu");
            if (sw) {
                rect(BUTTON, PadState.EXTRA, c - 9, 55, 6, 6, "capture");
                circle(BUTTON, PadState.HOME, c + 9, 55, 6.5f, "home");
            } else circle(BUTTON, PadState.HOME, c, 53, 7.5f, "home");
            // No such button on these controllers, so here it is only a mouse.
            if (mouse) circle(TOGGLE, TO_KEYBOARD, c, 33, 6, "keyboard");
            if (mouse) rect(TOUCHPAD, 0, c, 80, Math.min((w - 152) / 2 - 2, 26), 15, "MOUSE");
        }
    }

    /** Large sticks, with a big fire button beside the aiming thumb and sprint above the moving one. */
    private void shooter() {
        rect(TRIGGER_L, PadState.L2, 19, 11, 14, 8, top(0));
        rect(BUTTON, PadState.L1, 49, 11, 13, 8, top(2));
        rect(BUTTON, PadState.R1, w - 19, 11, 14, 8, top(3));
        rect(BUTTON, PadState.R3, w - 49, 11, 13, 8, ps ? "R3" : "RS");
        circle(BUTTON, PadState.L3, 13, 30, 7.5f, ps ? "L3" : "LS");
        circle(STICK_L, 0, 31, 60, 20, "");
        circle(DPAD, 0, 66, 81, 12, "");
        circle(STICK_R, 0, w - 58, 75, 19, "");
        circle(TRIGGER_R, PadState.R2, w - 18, 81, 13, top(1));
        face(w - 24, 45, 11, 6.8f);
        centre(47, 7);
    }

    /** Tall analog pedals on the right and a wide steering stick on the left. */
    private void racing() {
        rect(BUTTON, PadState.L1, 19, 11, 14, 8, top(2));
        rect(BUTTON, PadState.R1, w - 19, 11, 14, 8, top(3));
        rect(BUTTON, PadState.L3, 49, 11, 13, 8, ps ? "L3" : "LS");
        rect(BUTTON, PadState.R3, w - 49, 11, 13, 8, ps ? "R3" : "RS");
        circle(STICK_L, 0, 32, 60, 22, "");
        circle(DPAD, 0, 68, 81, 12, "");
        rect(PEDAL_R, PadState.R2, w - 17, 61, 13, 34, top(1));
        rect(PEDAL_L, PadState.L2, w - 46, 68, 13, 27, top(0));
        face(w - 77, 78, 9.6f, 5.8f);
        centre(47, 7);
    }

    /** Big D-pad and an eight-button arcade panel. Thumbs can press two neighbours together. */
    private void fighting() {
        rect(BUTTON, PadState.L3, 19, 11, 14, 8, ps ? "L3" : "LS");
        rect(BUTTON, PadState.R3, w - 19, 11, 14, 8, ps ? "R3" : "RS");
        circle(DPAD, 0, 34, 58, 24, "");
        String[] f = faceLabels();
        int[] masks = {PadState.WEST, PadState.NORTH, PadState.R1, PadState.L1,
                PadState.SOUTH, PadState.EAST, PadState.R2, PadState.L2};
        String[] names = {f[2], f[3], top(3), top(2), f[0], f[1], top(1), top(0)};
        float[] rise = {4, 0, 0, 2};
        for (int i = 0; i < 8; i++)
            circle(FACE, masks[i], w - 73 + 20.5f * (i % 4), (i < 4 ? 44 : 67) + rise[i % 4], 9.3f, names[i]);
        centre(90, 7);
    }

    /** Oversized D-pad and face buttons for 2D and classic games. */
    private void retro() {
        shoulders();
        circle(DPAD, 0, 33, 59, 23, "");
        face(w - 34, 59, 17, 11);
        centre(59, 14);
    }

    /** Like a phone game: each half of the screen is a stick, with the action buttons fanned around a big fire button. */
    private void mobile() {
        rect(TRIGGER_L, PadState.L2, 19, 11, 14, 8, top(0));
        rect(BUTTON, PadState.L1, 49, 11, 13, 8, top(2));
        rect(BUTTON, PadState.R3, w - 49, 11, 13, 8, ps ? "R3" : "RS");
        rect(BUTTON, PadState.R1, w - 19, 11, 14, 8, top(3));
        circle(BUTTON, PadState.L3, 12, 32, 7.5f, ps ? "L3" : "LS");
        circle(DPAD, 0, 68, 83, 12, "");
        circle(TRIGGER_R, PadState.R2, w - 20, 80, 12, top(1));
        String[] f = faceLabels();
        int[] masks = {PadState.SOUTH, PadState.WEST, PadState.NORTH, PadState.EAST}, turn = {195, 155, 116, 77}, name = {0, 2, 3, 1};
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(turn[i]);
            circle(FACE, masks[i], w - 20 + 25.5f * (float) Math.cos(a), 80 - 25.5f * (float) Math.sin(a), 7.5f, f[name[i]]);
        }
        centre(47, 7);
        areas();
    }

    /**
     * For AR glasses, or eyes on another screen. Everything is large and found from the phone's edges: index fingers rest on
     * the four top buttons, the right thumb on the face buttons, and sticks start wherever a thumb lands.
     */
    private void noLook() {
        rect(TRIGGER_L, PadState.L2, 17, 14, 16, 13, top(0));
        rect(TRIGGER_R, PadState.R2, w - 17, 14, 16, 13, top(1));
        rect(BUTTON, PadState.L1, 48.5f, 14, 14, 13, top(2));
        rect(BUTTON, PadState.R1, w - 48.5f, 14, 14, 13, top(3));
        float k = Math.min(1.5f, strip() / 25), y = 28;
        rect(BUTTON, PadState.SELECT, c - 17.5f * k, y, 7 * k, 6, sw ? "minus" : ps ? "share" : "view");
        if (mouse) rect(TOGGLE, TO_KEYBOARD, c - 5.1f * k, y, 4.3f * k, 6, "keyboard");
        rect(BUTTON, PadState.HOME, mouse ? c + 5.1f * k : c, y, 4.3f * k, 6, "home");
        rect(BUTTON, PadState.START, c + 17.5f * k, y, 7 * k, 6, sw ? "plus" : "menu");
        float half = Math.min(27, 22.5f + (w - 178) / 10);
        rect(ZONE_DPAD, 0, 69, 68, 19, 30, "");
        // Below each stick, its click. The same thumb can press it and slide on to steer.
        rect(BUTTON, PadState.L3, 23.5f, 89.5f, 22.5f, 9.5f, ps ? "L3" : "LS");
        float from = c + 2, to = w - 5 - 2 * half;
        rect(BUTTON, PadState.R3, (from + to) / 2, 89.5f, (to - from) / 2, 9.5f, ps ? "R3" : "RS");
        rect(ZONE_FACE, 0, w - 1 - half, 68, half, 31, "");
        areas();
    }

    /** The outer pair comes in with six lanes and the next with four, so each button keeps its key. */
    static final int[] LANES = {PadState.L1, PadState.LEFT, PadState.UP, PadState.NORTH, PadState.EAST, PadState.R1};

    /** For music games: lanes over the whole screen, and small buttons above them for the game's menus. */
    private void rhythm() {
        rect(BUTTON, PadState.SELECT, 10.5f, 9.5f, 9.5f, 7.5f, sw ? "minus" : ps ? "share" : "view");
        rect(BUTTON, PadState.DOWN, 31, 9.5f, 9.5f, 7.5f, "\u2193");
        rect(BUTTON, PadState.RIGHT, 51.5f, 9.5f, 9.5f, 7.5f, "\u2192");
        String[] f = faceLabels();
        rect(FACE, PadState.WEST, w - 51.5f, 9.5f, 9.5f, 7.5f, f[2]);
        rect(FACE, PadState.SOUTH, w - 31, 9.5f, 9.5f, 7.5f, f[0]);
        rect(BUTTON, PadState.START, w - 10.5f, 9.5f, 9.5f, 7.5f, sw ? "plus" : "menu");
        String[] names = {top(2), "\u2190", "\u2191", f[3], f[1], top(3)};
        float gap = 1.2f, wide = (w - 1) / lanes, top = 19.5f + dy, tall = height / unit - 1 - top;
        for (int i = 0; i < lanes; i++) {
            int which = i + (6 - lanes) / 2;
            items.add(new Item(LANE, LANES[which], (0.5f + wide * (i + 0.5f)) * unit, (top + tall / 2) * unit,
                    (wide - gap) / 2 * unit, tall / 2 * unit, false, names[which]));
        }
    }

    static final int[] FACES = {PadState.NORTH, PadState.EAST, PadState.SOUTH, PadState.WEST};   // clockwise from the top
    static final int[] ARROWS = {PadState.UP, PadState.RIGHT, PadState.DOWN, PadState.LEFT};

    String faceLabel(int wedge) { return faceLabels()[new int[]{3, 1, 0, 2}[wedge]]; }

    /** Both halves of the screen, under everything else and below the strip at the top. */
    private void areas() {
        float top = 20 + dy, tall = height / unit - top - 0.1f;
        items.add(new Item(AREA_L, 0, c / 2 * unit, (top + tall / 2) * unit, c / 2 * unit, tall / 2 * unit, false, ""));
        items.add(new Item(AREA_R, 0, (c + c / 2 - 0.1f) * unit, (top + tall / 2) * unit, c / 2 * unit, tall / 2 * unit, false, ""));
    }

    /** Where a floating stick is drawn while nobody touches it. */
    float restX(Item area) {
        return (area.kind == AREA_L ? game == NO_LOOK ? 25 : 34 : game == NO_LOOK ? c + (w - 47 - c) / 2 : w - 66) * unit;
    }
    float restY(Item area) { return ((area.kind == AREA_L ? 64 : 70) + dy) * unit; }

    void addHideButton() {
        circle(TOGGLE, TO_HIDE, c, 9, 6, "hide");
        usual.add(items.get(items.size() - 1));
    }

    private void shoulders() {
        rect(TRIGGER_L, PadState.L2, 19, 11, 14, 8, top(0));
        rect(TRIGGER_R, PadState.R2, w - 19, 11, 14, 8, top(1));
        rect(BUTTON, PadState.L1, 49, 11, 13, 8, top(2));
        rect(BUTTON, PadState.R1, w - 49, 11, 13, 8, top(3));
    }

    private void face(float x, float y, float apart, float r) {
        String[] f = faceLabels();
        circle(FACE, PadState.SOUTH, x, y + apart, r, f[0]);
        circle(FACE, PadState.EAST, x + apart, y, r, f[1]);
        circle(FACE, PadState.WEST, x - apart, y, r, f[2]);
        circle(FACE, PadState.NORTH, x, y - apart, r, f[3]);
    }

    /** One row of small system buttons, and the touchpad at the given height. */
    private void centre(float padY, float padHalf) {
        int count = 3 + (mouse ? 1 : 0) + (sw ? 1 : 0);
        float x = c - (count - 1) * 6.5f, y = 31;
        circle(BUTTON, PadState.SELECT, x, y, 5.5f, sw ? "minus" : ps ? "share" : "view"); x += 13;
        if (sw) { rect(BUTTON, PadState.EXTRA, x, y, 5.2f, 5.2f, "capture"); x += 13; }
        if (mouse) { circle(TOGGLE, TO_KEYBOARD, x, y, 5.5f, "keyboard"); x += 13; }
        circle(BUTTON, PadState.HOME, x, y, 5.5f, "home"); x += 13;
        circle(BUTTON, PadState.START, x, y, 5.5f, sw ? "plus" : "menu");
        float half = Math.min(16 + (w - 178) / 3, 26);
        if (ps) rect(mouse ? TOUCHPAD : BUTTON, PadState.EXTRA, c, padY, half, padHalf, "PAD");
        else if (mouse) rect(TOUCHPAD, 0, c, padY, half, padHalf, "MOUSE");
    }

    private String top(int i) {
        return (ps ? new String[]{"L2", "R2", "L1", "R1"}
                : sw ? new String[]{"ZL", "ZR", "L", "R"} : new String[]{"LT", "RT", "LB", "RB"})[i];
    }

    private String[] faceLabels() {
        return ps ? new String[]{"cross", "circle", "square", "triangle"}
                : sw ? new String[]{"B", "A", "Y", "X"} : new String[]{"A", "B", "X", "Y"};
    }

    /** Label, USB key code, width. A label like "! 1" shows the Shift symbol above. The key rows are 15 wide. */
    private static final Object[][] ROWS = {
            {"Esc", 0x29, 1f, "F1", 0x3A, 1f, "F2", 0x3B, 1f, "F3", 0x3C, 1f, "F4", 0x3D, 1f, "F5", 0x3E, 1f,
                    "F6", 0x3F, 1f, "F7", 0x40, 1f, "F8", 0x41, 1f, "F9", 0x42, 1f, "F10", 0x43, 1f,
                    "F11", 0x44, 1f, "F12", 0x45, 1f, "PrtSc", 0x46, 1f, "Del", 0x4C, 1f},
            {"~ `", 0x35, 1f, "! 1", 0x1E, 1f, "@ 2", 0x1F, 1f, "# 3", 0x20, 1f, "$ 4", 0x21, 1f, "% 5", 0x22, 1f,
                    "^ 6", 0x23, 1f, "& 7", 0x24, 1f, "* 8", 0x25, 1f, "( 9", 0x26, 1f, ") 0", 0x27, 1f,
                    "_ -", 0x2D, 1f, "+ =", 0x2E, 1f, "Backspace", 0x2A, 2f},
            {"Tab", 0x2B, 1.5f, "Q", 0x14, 1f, "W", 0x1A, 1f, "E", 0x08, 1f, "R", 0x15, 1f, "T", 0x17, 1f,
                    "Y", 0x1C, 1f, "U", 0x18, 1f, "I", 0x0C, 1f, "O", 0x12, 1f, "P", 0x13, 1f,
                    "{ [", 0x2F, 1f, "} ]", 0x30, 1f, "| \\", 0x31, 1.5f},
            {"Caps", 0x39, 1.75f, "A", 0x04, 1f, "S", 0x16, 1f, "D", 0x07, 1f, "F", 0x09, 1f, "G", 0x0A, 1f,
                    "H", 0x0B, 1f, "J", 0x0D, 1f, "K", 0x0E, 1f, "L", 0x0F, 1f, ": ;", 0x33, 1f,
                    "\" '", 0x34, 1f, "Enter", 0x28, 2.25f},
            {"Shift", 0xE1, 2f, "Z", 0x1D, 1f, "X", 0x1B, 1f, "C", 0x06, 1f, "V", 0x19, 1f, "B", 0x05, 1f,
                    "N", 0x11, 1f, "M", 0x10, 1f, "< ,", 0x36, 1f, "> .", 0x37, 1f, "? /", 0x38, 1f,
                    "Shift", 0xE5, 1f, "up", 0x52, 1f, "Menu", 0x65, 1f},
            {"Ctrl", 0xE0, 1.25f, "Win", 0xE3, 1.25f, "Alt", 0xE2, 1.25f, "", 0x2C, 6f, "AltGr", 0xE6, 1.25f,
                    "Ctrl", 0xE4, 1f, "left", 0x50, 1f, "down", 0x51, 1f, "right", 0x4F, 1f}};

    private void keyboard(float width, float height) {
        float edge = 1.5f * unit, gap = 0.6f * unit, key = (width - 2 * edge) / 15;
        float rowHeight = Math.min(height * 0.12f, key * 1.1f);
        float top = height - edge - ROWS.length * rowHeight;
        float padTop = 2 * unit, padBottom = top - 1.5f * unit;
        float padY = (padTop + padBottom) / 2, padHalf = (padBottom - padTop) / 2;
        items.add(new Item(TOUCHPAD, 0, width / 2, padY, width * 0.27f, padHalf, false, "MOUSE"));
        float half = padHalf / 2 - 0.5f * unit;
        items.add(new Item(TOGGLE, TO_TOUCH, width * 0.89f, padTop + half, width * 0.09f, half, false, "Touchpad"));
        items.add(new Item(TOGGLE, TO_PAD, width * 0.89f, padBottom - half, width * 0.09f, half, false, "Controller"));
        for (int r = 0; r < ROWS.length; r++) {
            float x = edge, y = top + (r + 0.5f) * rowHeight;
            for (int k = 0; k < ROWS[r].length; k += 3) {
                float wide = (Float) ROWS[r][k + 2] * key;
                items.add(new Item(KEY, (Integer) ROWS[r][k + 1], x + wide / 2, y,
                        wide / 2 - gap, rowHeight / 2 - gap, false, (String) ROWS[r][k]));
                x += wide;
            }
        }
    }

    /** Whole-screen touchpad, with room for three- and four-finger gestures. */
    private void touchpad(float width, float height) {
        float edge = 2 * unit, bar = 14 * unit, clicks = 15 * unit, gap = 1.5f * unit;
        items.add(new Item(TOGGLE, TO_KEYBOARD, width * 0.67f, edge + bar / 2, width * 0.1f, bar / 2, false, "Keyboard"));
        items.add(new Item(TOGGLE, TO_PAD, width * 0.89f, edge + bar / 2, width * 0.1f, bar / 2, false, "Controller"));
        float top = edge + bar + gap, bottom = height - edge - clicks - gap;
        items.add(new Item(TOUCHPAD, 0, width / 2, (top + bottom) / 2, width / 2 - edge, (bottom - top) / 2, false, ""));
        float y = height - edge - clicks / 2, side = (width - 2 * edge) * 0.4f, mid = width - 2 * edge - 2 * side;
        items.add(new Item(CLICK, PadState.LEFT_CLICK, edge + side / 2, y, side / 2 - gap / 2, clicks / 2, false, "Left"));
        items.add(new Item(CLICK, PadState.MIDDLE_CLICK, width / 2, y, mid / 2 - gap / 2, clicks / 2, false, "Middle"));
        items.add(new Item(CLICK, PadState.RIGHT_CLICK, width - edge - side / 2, y, side / 2 - gap / 2, clicks / 2, false, "Right"));
    }

    /** Game types, and the way into moving controls. */
    private void menu(float width, float height, int playing) {
        String[] names = {"Standard", "Shooter", "Racing", "Fighting", "Retro", "Mobile", "No-look", "Rhythm"};
        float edge = 4 * unit, gap = 2 * unit, each = (width - 2 * edge + gap) / 4, tall = height * 0.09f;
        items.add(new Item(NOTE, 0, width / 2, height * 0.18f, width / 2 - edge, 3 * unit, false, "Game type"));
        for (int i = 0; i < GAMES; i++)
            items.add(new Item(GAME, i, edge + each * (i % 4 + 0.5f) - gap / 2, height * (i < 4 ? 0.32f : 0.53f), (each - gap) / 2, tall, false, names[i]));
        List<Integer> goes = new ArrayList<>();
        List<String> says = new ArrayList<>();
        goes.add(TO_EDIT); says.add("Move and resize");
        if (playing == RHYTHM) { goes.add(TO_LANES); says.add("Lanes: " + lanes); }
        if (playing == MOBILE || playing == NO_LOOK) { goes.add(TO_SWIPE); says.add("Swipe to aim"); }
        if (mouse) { goes.add(TO_KEYS); says.add("Keyboard keys"); }   // no keyboard without a PC
        goes.add(TO_PAD); says.add("Back to playing");
        float wide = (width - 2 * edge + gap) / goes.size();
        for (int i = 0; i < goes.size(); i++)
            items.add(new Item(TOGGLE, goes.get(i), edge + wide * (i + 0.5f) - gap / 2, height * 0.77f, (wide - gap) / 2, tall, false, says.get(i)));
        items.add(new Item(NOTE, 0, width / 2, height * 0.93f, width / 2 - edge, 3 * unit, false, EDIT_HELP));
    }

    private void rect(int kind, int mask, float x, float y, float hw, float hh, String label) {
        items.add(new Item(kind, mask, x * unit, (y + dy) * unit, hw * unit, hh * unit, false, label));
    }

    private void circle(int kind, int mask, float x, float y, float r, String label) {
        items.add(new Item(kind, mask, x * unit, (y + dy) * unit, r * unit, r * unit, true, label));
    }
}

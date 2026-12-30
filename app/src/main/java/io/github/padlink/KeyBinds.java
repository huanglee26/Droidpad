package io.github.padlink;

import android.content.SharedPreferences;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One set of keyboard keys and mouse actions for the controller's buttons, for games without controller support. */
final class KeyBinds {
    /** What a stick does. */
    static final int WASD = 0, ARROWS = 1, MOUSE = 2, OFF = 3;
    /** Mouse actions sit above the USB key codes. */
    static final int NONE = 0, LEFT_CLICK = 0x101, RIGHT_CLICK = 0x102, MIDDLE_CLICK = 0x104, WHEEL_UP = 0x110, WHEEL_DOWN = 0x111;
    static final int BUTTONS = 18;   // as many as PadState has

    /** Everything a button can do, as groups of a title followed by name and code pairs. All exist on the PC side too. */
    static final Object[][] CHOICES = {
            {"Mouse", "Left click", LEFT_CLICK, "Right click", RIGHT_CLICK, "Middle click", MIDDLE_CLICK,
                    "Wheel up", WHEEL_UP, "Wheel down", WHEEL_DOWN},
            {"Common", "Space", 0x2C, "Enter", 0x28, "Esc", 0x29, "Tab", 0x2B, "Shift", 0xE1, "Ctrl", 0xE0, "Alt", 0xE2,
                    "Up", 0x52, "Down", 0x51, "Left", 0x50, "Right", 0x4F},
            {"Letters", "A", 0x04, "B", 0x05, "C", 0x06, "D", 0x07, "E", 0x08, "F", 0x09, "G", 0x0A, "H", 0x0B, "I", 0x0C,
                    "J", 0x0D, "K", 0x0E, "L", 0x0F, "M", 0x10, "N", 0x11, "O", 0x12, "P", 0x13, "Q", 0x14, "R", 0x15,
                    "S", 0x16, "T", 0x17, "U", 0x18, "V", 0x19, "W", 0x1A, "X", 0x1B, "Y", 0x1C, "Z", 0x1D},
            {"Numbers", "1", 0x1E, "2", 0x1F, "3", 0x20, "4", 0x21, "5", 0x22, "6", 0x23, "7", 0x24, "8", 0x25, "9", 0x26, "0", 0x27},
            {"Function keys", "F1", 0x3A, "F2", 0x3B, "F3", 0x3C, "F4", 0x3D, "F5", 0x3E, "F6", 0x3F, "F7", 0x40, "F8", 0x41,
                    "F9", 0x42, "F10", 0x43, "F11", 0x44, "F12", 0x45},
            {"Others", "`", 0x35, "-", 0x2D, "=", 0x2E, "[", 0x2F, "]", 0x30, "\\", 0x31, ";", 0x33, "'", 0x34, ",", 0x36,
                    ".", 0x37, "/", 0x38, "Backspace", 0x2A, "Delete", 0x4C, "Caps", 0x39, "PrtSc", 0x46, "Win", 0xE3,
                    "R Shift", 0xE5, "R Ctrl", 0xE4, "R Alt", 0xE6}};

    private static final float STICK_ON = 0.38f;   // on both axes at once this gives clean diagonals

    private static final String RHYTHM = "Rhythm";

    String name;
    int left = WASD, right = MOUSE, speed = 1;   // speed: 0 to 2
    final int[] codes = new int[BUTTONS];

    KeyBinds(String name) { this.name = name; }

    static String nameOf(int code) {
        for (Object[] group : CHOICES)
            for (int i = 1; i < group.length; i += 2) if ((Integer) group[i + 1] == code) return (String) group[i];
        return "";
    }

    int get(int mask) { return Integer.bitCount(mask) == 1 && mask < 1 << BUTTONS ? codes[Integer.numberOfTrailingZeros(mask)] : NONE; }

    KeyBinds put(int mask, int code) {
        codes[Integer.numberOfTrailingZeros(mask)] = code;
        return this;
    }

    static KeyBinds wasd() {
        return new KeyBinds("WASD and mouse")
                .put(PadState.SOUTH, 0x2C).put(PadState.EAST, 0xE0).put(PadState.WEST, 0x15).put(PadState.NORTH, 0x09)
                .put(PadState.L1, 0x14).put(PadState.R1, 0x08).put(PadState.L2, RIGHT_CLICK).put(PadState.R2, LEFT_CLICK)
                .put(PadState.SELECT, 0x2B).put(PadState.START, 0x29).put(PadState.L3, 0xE1).put(PadState.R3, 0x19)
                .put(PadState.UP, 0x1E).put(PadState.RIGHT, 0x1F).put(PadState.DOWN, 0x20).put(PadState.LEFT, 0x21)
                .put(PadState.EXTRA, 0x10);
    }

    static KeyBinds arrows() {
        KeyBinds b = new KeyBinds("Arrow keys")
                .put(PadState.SOUTH, 0x1D).put(PadState.EAST, 0x1B).put(PadState.WEST, 0x06).put(PadState.NORTH, 0x2C)
                .put(PadState.L1, 0x04).put(PadState.R1, 0x16).put(PadState.L2, 0xE0).put(PadState.R2, 0xE1)
                .put(PadState.SELECT, 0x29).put(PadState.START, 0x28)
                .put(PadState.UP, 0x52).put(PadState.RIGHT, 0x4F).put(PadState.DOWN, 0x51).put(PadState.LEFT, 0x50);
        b.left = ARROWS; b.right = OFF;
        return b;
    }

    /** The usual four-lane keys D F J K, with S and L outside them for six. */
    static KeyBinds rhythm() {
        KeyBinds b = new KeyBinds(RHYTHM)
                .put(PadState.L1, 0x16).put(PadState.LEFT, 0x07).put(PadState.UP, 0x09)
                .put(PadState.NORTH, 0x0D).put(PadState.EAST, 0x0E).put(PadState.R1, 0x0F)
                .put(PadState.DOWN, 0x51).put(PadState.RIGHT, 0x4F).put(PadState.SOUTH, 0x28).put(PadState.WEST, 0x2C)
                .put(PadState.SELECT, 0x29).put(PadState.START, 0x2B);
        b.left = b.right = OFF;
        return b;
    }

    // ---- playing ----

    /** Turns the controller into keys and clicks. Typing and touchpad input pass through. Returns the wheel direction held. */
    int apply(PadState in, PadState out) {
        out.set(in);
        out.buttons = out.lt = out.rt = out.lx = out.ly = out.rx = out.ry = 0;
        int wheel = 0, held = in.buttons;
        if (in.lt > 60) held |= PadState.L2;
        if (in.rt > 60) held |= PadState.R2;
        // Movement first: a keyboard report only has room for six keys.
        stick(left, in.lx, in.ly, out);
        stick(right, in.rx, in.ry, out);
        for (int i = 0; i < BUTTONS; i++) {
            if ((held >> i & 1) == 0) continue;
            if (codes[i] == WHEEL_UP) wheel++;
            else if (codes[i] == WHEEL_DOWN) wheel--;
            else if (codes[i] >= 0x100) out.mouse |= codes[i] & 7;
            else press(codes[i], out);
        }
        return wheel;
    }

    private static void press(int code, PadState out) {
        if (code >= 0xE0) out.mods |= 1 << (code - 0xE0);
        else if (code != NONE) out.addKey(code);
    }

    private static void stick(int what, int x, int y, PadState out) {
        if (what > ARROWS) return;
        int[] keys = what == WASD ? new int[]{0x1A, 0x16, 0x04, 0x07} : new int[]{0x52, 0x51, 0x50, 0x4F};
        int on = (int) (STICK_ON * 32767);
        if (y > on) press(keys[0], out);
        if (y < -on) press(keys[1], out);
        if (x < -on) press(keys[2], out);
        if (x > on) press(keys[3], out);
    }

    /** Mouse speed in dots per second, right and down. */
    float[] mouse(PadState in) {
        float[] a = aim(left == MOUSE, in.lx, in.ly), b = aim(right == MOUSE, in.rx, in.ry);
        return new float[]{a[0] + b[0], a[1] + b[1]};
    }

    private float[] aim(boolean on, int x, int y) {
        float fx = x / 32767f, fy = y / 32767f, far = (float) Math.hypot(fx, fy), dead = 0.12f;
        if (!on || far <= dead) return new float[2];
        // Slow near the middle for precise aim, fast at the edge.
        float fast = (float) Math.pow(Math.min(1, (far - dead) / (1 - dead)), 1.7) * new float[]{600, 1200, 2200}[speed];
        return new float[]{fx / far * fast, -fy / far * fast};
    }

    // ---- saving ----

    String format() {
        StringBuilder s = new StringBuilder();
        try { s.append(URLEncoder.encode(name, "UTF-8")); }
        catch (UnsupportedEncodingException never) { throw new AssertionError(never); }
        s.append('|').append(left).append('|').append(right).append('|').append(speed);
        for (int c : codes) s.append('|').append(c);
        return s.toString();
    }

    /** Never empty: the two ready-made sets come first on a new phone. Skips damaged lines. */
    static List<KeyBinds> parse(String text) {
        List<KeyBinds> all = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] p = line.split("\\|");
            if (p.length != 4 + BUTTONS) continue;
            try {
                KeyBinds b = new KeyBinds(URLDecoder.decode(p[0], "UTF-8"));
                b.left = limit(p[1], OFF); b.right = limit(p[2], OFF); b.speed = limit(p[3], 2);
                for (int i = 0; i < BUTTONS; i++) {
                    int code = Integer.parseInt(p[4 + i]);
                    b.codes[i] = nameOf(code).isEmpty() ? NONE : code;
                }
                all.add(b);
            } catch (RuntimeException | UnsupportedEncodingException damaged) { /* skip that one */ }
        }
        if (all.isEmpty()) all.addAll(Arrays.asList(wasd(), arrows()));
        return all;
    }

    private static int limit(String number, int most) { return Math.max(0, Math.min(most, Integer.parseInt(number))); }

    static List<KeyBinds> load(SharedPreferences prefs) {
        List<KeyBinds> all = parse(prefs.getString("binds", ""));
        // Came later than the others, so add it once for everyone. After that the user may delete it.
        if (!prefs.getBoolean("bindsRhythm", false)) all.add(rhythm());
        return all;
    }

    /** The Rhythm game type remembers its own choice, so switching to it brings the right keys. */
    private static String nowKey(boolean rhythm) { return rhythm ? "bindsNowRhythm" : "bindsNow"; }
    private static boolean rhythmNow(SharedPreferences prefs) { return prefs.getInt("game", 0) == PadLayout.RHYTHM; }

    static int chosen(SharedPreferences prefs, List<KeyBinds> all) {
        int usual = 0;
        if (rhythmNow(prefs)) for (int i = 0; i < all.size(); i++) if (all.get(i).name.equals(RHYTHM)) usual = i;
        return Math.max(0, Math.min(all.size() - 1, prefs.getInt(nowKey(rhythmNow(prefs)), usual)));
    }

    /** Set number gone was deleted: the choice of the other game types must still point at the same set. */
    static void deleted(SharedPreferences prefs, int gone) {
        String other = nowKey(!rhythmNow(prefs));
        int was = prefs.getInt(other, -1);
        if (was >= gone && was > 0) prefs.edit().putInt(other, was - 1).apply();
    }

    static KeyBinds current(SharedPreferences prefs) {
        List<KeyBinds> all = load(prefs);
        return all.get(chosen(prefs, all));
    }

    static void store(SharedPreferences prefs, List<KeyBinds> all, int now) {
        StringBuilder s = new StringBuilder();
        for (KeyBinds b : all) s.append(b.format()).append('\n');
        prefs.edit().putString("binds", s.toString()).putBoolean("bindsRhythm", true).putInt(nowKey(rhythmNow(prefs)), now).apply();
    }
}

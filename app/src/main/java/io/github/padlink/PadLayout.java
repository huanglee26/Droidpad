package io.github.padlink;

import java.util.ArrayList;
import java.util.List;

/** Where everything sits on screen for each controller style. Plain maths, no Android classes. */
final class PadLayout {
    static final int XBOX = 0, PLAYSTATION = 1, SWITCH = 2, KEYBOARD = 3;
    static final int BUTTON = 0, FACE = 1, STICK_L = 2, STICK_R = 3, DPAD = 4, TRIGGER_L = 5, TRIGGER_R = 6, TOUCHPAD = 7,
            TOGGLE = 8, KEY = 9;

    static final class Item {
        final int kind, mask;
        final float x, y, hw, hh;   // centre and half size
        final boolean round;
        final String label;
        Item(int kind, int mask, float x, float y, float hw, float hh, boolean round, String label) {
            this.kind = kind; this.mask = mask; this.x = x; this.y = y;
            this.hw = hw; this.hh = hh; this.round = round; this.label = label;
        }
        boolean hit(float px, float py, float grow) {
            float dx = Math.abs(px - x), dy = Math.abs(py - y);
            if (round) return dx * dx + dy * dy <= (hw + grow) * (hw + grow);
            return dx <= hw + grow && dy <= hh + grow;
        }
    }

    final List<Item> items = new ArrayList<>();
    final int style;
    final float unit, statusX, statusY, statusMaxWidth;
    private final float w, dy;

    PadLayout(int style, float width, float height, boolean mouse) {
        this.style = style;
        unit = Math.min(height / 100f, width / 178f);
        w = width / unit;
        if (style == KEYBOARD) {
            dy = 0;
            statusX = width * 0.115f; statusY = 9 * unit; statusMaxWidth = width * 0.2f;
            keyboard(width, height);
            return;
        }
        dy = (height / unit - 100) * 0.6f;   // tall screens: keep controls near the thumbs
        statusX = width / 2; statusY = (dy + 9) * unit; statusMaxWidth = (w - 2 * 66) * unit;

        boolean ps = style == PLAYSTATION, sw = style == SWITCH;
        String[] top = ps ? new String[]{"L2", "R2", "L1", "R1"}
                : sw ? new String[]{"ZL", "ZR", "L", "R"} : new String[]{"LT", "RT", "LB", "RB"};
        rect(TRIGGER_L, PadState.L2, 19, 11, 14, 8, top[0]);
        rect(TRIGGER_R, PadState.R2, w - 19, 11, 14, 8, top[1]);
        rect(BUTTON, PadState.L1, 49, 11, 13, 8, top[2]);
        rect(BUTTON, PadState.R1, w - 49, 11, 13, 8, top[3]);

        // Outer-upper and inner-lower spots; PlayStation swaps the left pair.
        float ox = 30, oy = 46, ix = 60, iy = 79;
        circle(STICK_L, 0, ps ? ix : ox, ps ? iy : oy, 16, "");
        circle(DPAD, 0, ps ? ox : ix, ps ? oy : iy, 15, "");
        circle(STICK_R, 0, w - ix, iy, 16, "");
        circle(BUTTON, PadState.L3, 20, 83, 7, ps ? "L3" : "LS");
        circle(BUTTON, PadState.R3, w - 20, 83, 7, ps ? "R3" : "RS");

        String[] f = ps ? new String[]{"cross", "circle", "square", "triangle"}
                : sw ? new String[]{"B", "A", "Y", "X"} : new String[]{"A", "B", "X", "Y"};
        float fx = w - ox, d = 13;
        circle(FACE, PadState.SOUTH, fx, oy + d, 7.8f, f[0]);
        circle(FACE, PadState.EAST, fx + d, oy, 7.8f, f[1]);
        circle(FACE, PadState.WEST, fx - d, oy, 7.8f, f[2]);
        circle(FACE, PadState.NORTH, fx, oy - d, 7.8f, f[3]);

        float c = w / 2;
        if (ps) {
            rect(mouse ? TOUCHPAD : BUTTON, PadState.EXTRA, c, 43, Math.min(17 + (w - 178) / 4, 26), 14, "PAD");
            float side = Math.min(17 + (w - 178) / 4, 26) + 10;
            circle(BUTTON, PadState.SELECT, c - side, 34, 6, "share");
            circle(BUTTON, PadState.START, c + side, 34, 6, "menu");
            circle(BUTTON, PadState.HOME, mouse ? c - 8 : c, mouse ? 65 : 66, mouse ? 6 : 7, "home");
            if (mouse) circle(TOGGLE, 0, c + 8, 65, 6, "keyboard");
        } else {
            circle(BUTTON, PadState.SELECT, c - 17, 37, 6, sw ? "minus" : "view");
            circle(BUTTON, PadState.START, c + 17, 37, 6, sw ? "plus" : "menu");
            if (sw) {
                rect(BUTTON, PadState.EXTRA, c - 9, 55, 6, 6, "capture");
                circle(BUTTON, PadState.HOME, c + 9, 55, 6.5f, "home");
            } else circle(BUTTON, PadState.HOME, c, 53, 7.5f, "home");
            // No such button on these controllers, so here it is only a mouse.
            if (mouse) circle(TOGGLE, 0, c, 33, 6, "keyboard");
            if (mouse) rect(TOUCHPAD, 0, c, 80, Math.min((w - 152) / 2 - 2, 26), 15, "MOUSE");
        }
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
        items.add(new Item(TOGGLE, 0, width * 0.89f, padY, width * 0.09f, Math.min(padHalf, 10 * unit), false, "Controller"));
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

    private void rect(int kind, int mask, float x, float y, float hw, float hh, String label) {
        items.add(new Item(kind, mask, x * unit, (y + dy) * unit, hw * unit, hh * unit, false, label));
    }

    private void circle(int kind, int mask, float x, float y, float r, String label) {
        items.add(new Item(kind, mask, x * unit, (y + dy) * unit, r * unit, r * unit, true, label));
    }
}

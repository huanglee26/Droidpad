package io.github.padlink;

import java.util.ArrayList;
import java.util.List;

/** Where each controller input touches the screen, for games without controller support. Plain maths, no Android classes. */
final class TapMap {
    /** Inputs 0 to 17 are the bits of PadState.buttons. */
    static final int MOVE = 18, AIM = 19, INPUTS = 20, SETS = 5;
    static final int SMALLEST = 1, BIGGEST = 20, WHOLE = 10000;

    private static final String[][] NAMES = {
            {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "View", "Menu", "Home", "LS", "RS", "Up", "Down", "Left", "Right", "Extra"},
            {"Cross", "Circle", "Square", "Tri", "L1", "R1", "L2", "R2", "Share", "Opt", "PS", "L3", "R3", "Up", "Down", "Left", "Right", "PAD"},
            {"B", "A", "Y", "X", "L", "R", "ZL", "ZR", "Minus", "Plus", "Home", "LS", "RS", "Up", "Down", "Left", "Right", "Capture"}};

    /** One place to touch. x and y run from 0 to WHOLE across the screen. */
    static final class Spot {
        final int input;
        int x, y, size;   // size: how far the movement finger goes, or how fast the aim is
        Spot(int input, int x, int y, int size) { this.input = input; this.x = x; this.y = y; this.size = size; }
    }

    final List<Spot> spots = new ArrayList<>();

    static String prefKey(int set) { return "taps." + set; }

    static String name(int style, int input) {
        return input == MOVE ? "Move" : input == AIM ? "Aim" : NAMES[Math.max(0, Math.min(2, style))][input];
    }

    Spot find(int input) {
        for (Spot s : spots) if (s.input == input) return s;
        return null;
    }

    /** The spot for an input, made at a sensible place if there is none yet. */
    Spot add(int input) {
        Spot s = find(input);
        if (s != null) return s;
        s = input == MOVE ? new Spot(MOVE, 1700, 7000, 10) : input == AIM ? new Spot(AIM, 6800, 4500, 8)
                : new Spot(input, 4000 + 500 * (spots.size() % 5), 5000, 10);
        spots.add(s);
        return s;
    }

    String format() {
        StringBuilder t = new StringBuilder();
        for (Spot s : spots)
            t.append(t.length() == 0 ? "" : ";").append(s.input).append(':').append(s.x).append(':').append(s.y).append(':').append(s.size);
        return t.toString();
    }

    /** Skips anything damaged. */
    static TapMap parse(String text) {
        TapMap m = new TapMap();
        for (String part : text.split(";")) {
            String[] v = part.split(":");
            if (v.length != 4) continue;
            try {
                int input = Integer.parseInt(v[0]);
                if (input < 0 || input >= INPUTS || m.find(input) != null) continue;
                m.spots.add(new Spot(input, limit(v[1], 0, WHOLE), limit(v[2], 0, WHOLE), limit(v[3], SMALLEST, BIGGEST)));
            } catch (NumberFormatException damaged) { /* skip that one */ }
        }
        return m;
    }

    private static int limit(String number, int least, int most) { return Math.max(least, Math.min(most, Integer.parseInt(number))); }
}

package io.github.padlink;

import java.util.LinkedHashMap;
import java.util.Map;

/** How far the user moved each control from its usual place, and its size in percent. Plain maths, no Android classes. */
final class LayoutEdits {
    static final int SMALLEST = 60, BIGGEST = 200;

    /** Control id to {right, down, size}. Distances are tenths of a layout unit, so they suit any screen. */
    private final Map<String, int[]> all = new LinkedHashMap<>();

    static String prefKey(int style, int game) { return "edits." + style + "." + game; }

    int[] get(String id) {
        int[] e = all.get(id);
        return e == null ? new int[]{0, 0, 100} : e.clone();
    }

    boolean has(String id) { return all.containsKey(id); }
    boolean isEmpty() { return all.isEmpty(); }
    void clear() { all.clear(); }

    void put(String id, int right, int down, int size) {
        size = Math.max(SMALLEST, Math.min(BIGGEST, size));
        if (right == 0 && down == 0 && size == 100) all.remove(id);
        else all.put(id, new int[]{right, down, size});
    }

    String format() {
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, int[]> e : all.entrySet()) {
            int[] v = e.getValue();
            s.append(s.length() == 0 ? "" : ";").append(e.getKey()).append('=')
                    .append(v[0]).append(':').append(v[1]).append(':').append(v[2]);
        }
        return s.toString();
    }

    /** Skips anything damaged. */
    static LayoutEdits parse(String text) {
        LayoutEdits made = new LayoutEdits();
        for (String part : text.split(";")) {
            String[] pair = part.split("="), v = pair.length == 2 ? pair[1].split(":") : new String[0];
            if (v.length != 3) continue;
            try { made.put(pair[0], Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2])); }
            catch (NumberFormatException ignored) { }
        }
        return made;
    }
}

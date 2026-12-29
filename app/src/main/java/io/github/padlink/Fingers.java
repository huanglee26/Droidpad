package io.github.padlink;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Turns "these fingers are down now" into the exact sequence of touch events Android expects. No Android classes. */
final class Fingers {
    static final int DOWN = 0, UP = 1, MOVE = 2, CANCEL = 3, POINTER_DOWN = 5, POINTER_UP = 6;   // as in MotionEvent

    /** at says which finger an up or down is about. points holds x, y for each id. */
    interface Out { void event(int action, int at, int[] ids, float[] points); }

    private final Out out;
    private final TreeMap<Integer, int[]> down = new TreeMap<>();

    Fingers(Out out) { this.out = out; }

    /** Ids with x and y, all fingers that should be down. */
    void frame(int[] all) {
        Map<Integer, int[]> want = new TreeMap<>();
        for (int i = 0; i + 2 < all.length; i += 3) want.put(all[i], new int[]{all[i + 1], all[i + 2]});
        for (int id : new ArrayList<>(down.keySet())) if (!want.containsKey(id)) {
            send(down.size() == 1 ? UP : POINTER_UP, id);
            down.remove(id);
        }
        boolean moved = false;
        for (Map.Entry<Integer, int[]> f : down.entrySet()) {
            int[] to = want.get(f.getKey());
            moved |= to[0] != f.getValue()[0] || to[1] != f.getValue()[1];
            f.setValue(to);
        }
        if (moved) send(MOVE, down.firstKey());
        for (Map.Entry<Integer, int[]> f : want.entrySet()) if (!down.containsKey(f.getKey())) {
            down.put(f.getKey(), f.getValue());
            send(down.size() == 1 ? DOWN : POINTER_DOWN, f.getKey());
        }
    }

    /** For when everything stops: nothing may stay pressed. */
    void cancel() {
        if (!down.isEmpty()) send(CANCEL, down.firstKey());
        down.clear();
    }

    private void send(int action, int finger) {
        List<Integer> order = new ArrayList<>(down.keySet());
        int[] ids = new int[order.size()];
        float[] points = new float[2 * ids.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = order.get(i);
            points[2 * i] = down.get(ids[i])[0]; points[2 * i + 1] = down.get(ids[i])[1];
        }
        out.event(action, order.indexOf(finger), ids, points);
    }
}

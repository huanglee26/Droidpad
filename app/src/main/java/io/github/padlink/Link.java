package io.github.padlink;

import android.os.Handler;
import android.os.Looper;

/** A connection to whatever the phone is controlling. */
abstract class Link {
    enum Status { WAITING, CONNECTED, ERROR }

    interface Listener {
        void onStatus(Status status, String text);
        void onRumble(int strength);
    }

    /** The link in use; shared by the setup and controller screens. */
    static Link current;

    private static final java.util.ArrayDeque<String> LOG = new java.util.ArrayDeque<>();

    /** Short history for the Connection details screen. */
    static void log(String line) {
        synchronized (LOG) {
            LOG.add(String.format(java.util.Locale.US, "%tT  %s", System.currentTimeMillis(), line));
            if (LOG.size() > 60) LOG.remove();
        }
    }

    static String history() {
        synchronized (LOG) { return LOG.isEmpty() ? "Nothing yet. Start the controller first." : String.join("\n", LOG); }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Listener listener;
    private volatile Status status = Status.WAITING;
    private volatile String text = "Connecting…";

    abstract void start();
    abstract void stop();
    abstract void update(PadState s);
    /** Called when a screen returns to the front. */
    void resume() { }

    void setListener(Listener l) {
        listener = l;
        if (l != null) l.onStatus(status, text);
    }

    protected void report(Status s, String t) {
        if (s == status && t.equals(text)) return;
        if (s != status || s != Status.CONNECTED) log(s + ": " + t);
        status = s; text = t;
        main.post(() -> { Listener l = listener; if (l != null) l.onStatus(s, t); });
    }

    protected void rumble(int strength) {
        main.post(() -> { Listener l = listener; if (l != null) l.onRumble(strength); });
    }

    static void replace(Link next) {
        if (current != null) { current.setListener(null); current.stop(); }
        current = next;
        if (next != null) next.start();
    }
}

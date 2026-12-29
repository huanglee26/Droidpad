package io.github.padlink;

import android.content.SharedPreferences;

/** Remembers moved controls and the chosen game type for a PadView. */
class LayoutStore {
    private final SharedPreferences prefs;

    LayoutStore(SharedPreferences prefs) { this.prefs = prefs; }

    LayoutEdits load(int style, int game) {
        return LayoutEdits.parse(prefs.getString(LayoutEdits.prefKey(style, game), ""));
    }

    void save(int style, int game, LayoutEdits edits) {
        prefs.edit().putString(LayoutEdits.prefKey(style, game), edits.format()).apply();
    }

    /** Whether the aiming side of the Mobile layout follows swipes instead of being a stick. */
    boolean swipe() { return prefs.getBoolean("swipe", false); }
    void swipe(boolean on) { prefs.edit().putBoolean("swipe", on).apply(); }

    void picked(int game) { prefs.edit().putInt("game", game).apply(); }
}

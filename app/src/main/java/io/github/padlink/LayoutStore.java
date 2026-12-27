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

    void picked(int game) { prefs.edit().putInt("game", game).apply(); }
}

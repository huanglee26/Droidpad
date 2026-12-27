package io.github.padlink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

/** Moves and resizes controls without being connected to anything. */
public class LayoutEditActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        SharedPreferences prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        PadView pad = new PadView(this, prefs.getInt("layout", PadLayout.XBOX), prefs.getInt("game", PadLayout.STANDARD),
                false, prefs.getBoolean("haptics", true), prefs.getBoolean("mouse", true), false, s -> { });
        pad.setStore(new LayoutStore(prefs));
        pad.editOnly(this::finish);
        setContentView(pad);
        if (saved == null) Toast.makeText(this, PadLayout.EDIT_HELP, Toast.LENGTH_LONG).show();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) PadActivity.fillScreen(this);
    }
}
